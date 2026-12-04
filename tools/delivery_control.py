"""Select a new reviewed GitHub delivery request from a trusted main push."""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

REQUEST = ".github/release/request.json"
SHA = re.compile(r"[0-9a-f]{40}")


def require(value, message):
    if not value:
        raise ValueError(message)


def git(*args, check=True):
    return subprocess.run(["git", *args], check=check, text=True, capture_output=True)


def parse_request(raw):
    def unique_fields(pairs):
        result = dict(pairs)
        require(len(result) == len(pairs), "Duplicate delivery request field")
        return result

    request = json.loads(raw, object_pairs_hook=unique_fields)
    require(isinstance(request, dict) and set(request) == {"pr", "head", "host", "issued"},
            "Expected pr, head, host and issued in delivery request")
    require(type(request["pr"]) is int and request["pr"] > 0, "Invalid reviewed PR number")
    require(isinstance(request["head"], str) and SHA.fullmatch(request["head"])
            and request["head"] != "0" * 40, "Expected complete reviewed head SHA")
    require(request["host"] == "github", "AppDate delivery is GitHub-only")
    require(isinstance(request["issued"], str) and request["issued"].strip(),
            "Missing delivery issuance value")
    return request


def request_at(source):
    require(git("cat-file", "-t", source).stdout.strip() == "commit", "Expected commit boundary")
    result = git("show", f"{source}:{REQUEST}", check=False)
    return result.stdout if result.returncode == 0 else None


def select(before, after, host):
    """Return the current request only when this push newly changes it."""
    require(host == "github", "AppDate delivery is GitHub-only")
    for value in (before, after):
        require(isinstance(value, str) and SHA.fullmatch(value), "Missing push boundary")
    # Importing a mirror/branch is not a new delivery instruction.
    if "0" * 40 in (before, after) or before == after:
        return None
    previous, current = request_at(before), request_at(after)
    if current is None or previous == current:
        return None
    request = parse_request(current)
    # Whitespace/reordering alone is not a new instruction. A failed candidate
    # can be requested again by changing only its issuance value.
    if previous is not None:
        try:
            if parse_request(previous) == request:
                return None
        except (ValueError, TypeError):
            pass  # A corrected malformed request is a new, valid instruction.
    if request["host"] != host:
        return None
    require(git("cat-file", "-t", request["head"]).stdout.strip() == "commit",
            "Reviewed source commit is not available")
    return request


def main(action, host=None):
    require(action == "select" and host == "github", "Invalid selector")
    selected = None
    if os.environ.get("GITHUB_EVENT_NAME") == "push":
        sha = os.environ["GITHUB_SHA"]
        require(os.environ.get("GITHUB_REF") == "refs/heads/main"
                and SHA.fullmatch(sha) and git("rev-parse", "HEAD").stdout.strip() == sha,
                "Expected checked-out trusted main")
        event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
        require(event.get("ref") == "refs/heads/main" and event.get("after") == sha
                and not event.get("forced") and not event.get("deleted"), "Invalid main push envelope")
        selected = select(event.get("before"), sha, host)
    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        print("allowed=" + str(selected is not None).lower(), file=output)
        if selected:
            print("head=" + selected["head"], file=output)
            print("pr=" + str(selected["pr"]), file=output)
    print("Delivery request selected" if selected else "No new delivery request for this host")


if __name__ == "__main__":
    main(*sys.argv[1:])
