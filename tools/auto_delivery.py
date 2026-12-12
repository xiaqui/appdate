"""Authorize AppDate delivery from trusted main using GitHub's CI and PR records."""
import argparse
import base64
from datetime import datetime
import http.client
import json
import os
from pathlib import Path
import re
import subprocess
import urllib.error
import urllib.request

from delivery_control import REQUEST, SHA, git, parse_request, request_at
from delivery_release import NoRedirect, checked_url
from delivery_version import parse_version

WORKFLOW_NAME = "AppDate keyless check"
WORKFLOW_PATH = ".github/workflows/keyless-check.yml"
APPROVAL = "APPDATE_RELEASE_APPROVED"
CANCEL = "APPDATE_RELEASE_CANCELLED"
REQUIRED = {
    "verify": {"Confirm source and base", "Select checks affected by this PR", "Delivery regression",
               "Unit tests, lint and debug APK build (no formal key)", "Upload keyless APK pair"},
    **{f"device ({api})": {"Download keyless APK pair", "Confirm source and APK pair",
                          "Enable KVM", "Run AppDate device checks"} for api in (23, 24, 29, 34)},
}


class GateError(Exception):
    pass


def require(condition, reason):
    if not condition:
        raise GateError(reason)


def positive(value):
    return type(value) is int and value > 0


def timestamp(value):
    time = datetime.fromisoformat(value.replace("Z", "+00:00"))
    require(time.utcoffset() is not None, "Unusable GitHub timestamp")
    return time


def sha(value):
    return isinstance(value, str) and SHA.fullmatch(value) and value != "0" * 40


class GitHub:
    def __init__(self, repository, token, api):
        require(re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository) and token,
                "Missing repository or token")
        self.repo = repository
        self.root = checked_url(api) + "/repos/" + repository
        self.token = token
        self.opener = urllib.request.build_opener(NoRedirect())

    def request(self, method, path, payload=None, missing=False):
        data = None if payload is None else json.dumps(payload).encode()
        req = urllib.request.Request(self.root + path, data=data, method=method, headers={
            "Authorization": "Bearer " + self.token,
            "Accept": "application/vnd.github+json",
            "Content-Type": "application/json",
            "X-GitHub-Api-Version": "2022-11-28",
        })
        label = f"{method} {path.split('?')[0]}"
        try:
            with self.opener.open(req, timeout=30) as response:
                require(response.status == (200 if method == "GET" else 201),
                        f"{label}: unexpected HTTP {response.status}")
                return json.load(response)
        except urllib.error.HTTPError as error:
            if missing and error.code == 404:
                return None
            raise GateError(f"{label}: HTTP {error.code}") from None
        except (OSError, ValueError, http.client.HTTPException):
            raise GateError(f"{label}: no usable response") from None

    def paginate(self, path, field=None):
        items = []
        total = None
        for page in range(1, 101):
            reply = self.request("GET", f"{path}?per_page=100&page={page}")
            if field is not None:
                count = reply["total_count"]
                require(type(count) is int and count >= 0 and total in (None, count),
                        "Inconsistent paginated API count")
                total = count
                reply = reply[field]
            require(isinstance(reply, list) and len(reply) <= 100, "Invalid paginated API response")
            items.extend(reply)
            if (total is not None and len(items) >= total) or len(reply) < 100:
                require(total is None or len(items) == total, "Incomplete paginated API response")
                return items
        raise GateError("API pagination limit exceeded")

    def contents(self, path, ref):
        item = self.request("GET", f"/contents/{path}?ref={ref}")
        require(item.get("type") == "file" and item.get("encoding") == "base64",
                "Expected a base64 repository file")
        return base64.b64decode("".join(item["content"].split()), validate=True).decode("utf-8")

    def comment(self, pr, body):
        reply = self.request("POST", f"/issues/{pr}/comments", {"body": body})
        require(positive(reply.get("id")) and is_actions_bot(reply) and reply.get("body") == body,
                "PR comment response did not confirm the write")

    def comments(self, pr):
        return self.paginate(f"/issues/{pr}/comments")


def is_actions_bot(comment):
    user = comment.get("user") or {}
    return user.get("login") == "github-actions[bot]" and user.get("type") == "Bot"


def exact_comment(comments, command, pr, head, before=None):
    body = f"{command}\npr={pr}\nhead={head}"
    matches = []
    for comment in comments:
        user = comment.get("user") or {}
        if comment.get("body") != body or user.get("login") != "xiaqui" or user.get("type") != "User":
            continue
        created = timestamp(comment["created_at"])
        updated = timestamp(comment["updated_at"])
        if positive(comment.get("id")) and created == updated and (before is None or created < before):
            matches.append((created, comment["id"]))
    return max(matches, default=None)


def trusted_environment(event_name):
    trusted = os.environ["GITHUB_SHA"]
    require(os.environ.get("GITHUB_EVENT_NAME") == event_name
            and os.environ.get("GITHUB_REF") == "refs/heads/main" and sha(trusted)
            and git("rev-parse", "HEAD").stdout.strip() == trusted, "Trusted main checkout mismatch")
    return trusted


def run_link(api, event):
    """Resolve a PR only when both the event and the current API agree on its identity."""
    envelope = event["workflow_run"]
    repository = event["repository"]
    run_id = envelope["id"]
    repo_id = repository["id"]
    require(event["action"] == "completed" and repository["full_name"] == api.repo
            and positive(repo_id) and positive(run_id), "Invalid workflow_run envelope")
    run = api.request("GET", f"/actions/runs/{run_id}")
    require(run["id"] == run_id and run["repository"]["id"] == repo_id
            and run["head_repository"]["id"] == repo_id and run["head_repository"]["fork"] is False
            and run["event"] == envelope["event"] == "pull_request"
            and run["path"] == WORKFLOW_PATH and run["status"] == envelope["status"] == "completed"
            and run["head_sha"] == envelope["head_sha"] and sha(run["head_sha"]),
            "Verification run identity, repository, or event differs")
    workflow = api.request("GET", "/actions/workflows/keyless-check.yml")
    require(positive(workflow.get("id")) and workflow["id"] == run["workflow_id"] == envelope["workflow_id"]
            and workflow["path"] == WORKFLOW_PATH and workflow["name"] == WORKFLOW_NAME,
            "Unexpected verification workflow identity")
    linked = run["pull_requests"]
    event_prs = envelope["pull_requests"]
    require(len(linked) == len(event_prs) == 1
            and positive(linked[0].get("number")) and linked[0]["number"] == event_prs[0]["number"],
            "Verification run is not linked to exactly one PR")
    for item in (linked[0], event_prs[0]):
        require(item["head"]["sha"] == run["head_sha"] and item["base"]["ref"] == "main"
                and sha(item["base"]["sha"]) and item["base"]["sha"] == linked[0]["base"]["sha"]
                and all(item[ref]["repo"]["id"] == repo_id for ref in ("head", "base")),
                "Verification run PR linkage is incomplete or mismatched")
    pr_number = linked[0]["number"]
    base = linked[0]["base"]["sha"]
    return run, pr_number, base


def target_label(run, pr_number, base):
    prefix = "AppDate keyless pull_request labeled label="
    suffix = f" pr={pr_number} head={run['head_sha']} base={base}"
    title = run.get("display_title", "")
    require(title.startswith(prefix) and title.endswith(suffix),
            "Verification display title differs")
    return title[len(prefix):-len(suffix)] == "verify-preview"


def current_main(api):
    repo = api.request("GET", "")
    require(repo["full_name"] == api.repo and repo["default_branch"] == "main"
            and repo["archived"] is False, "Expected current unarchived main repository")
    main = api.request("GET", "/branches/main")["commit"]["sha"]
    require(sha(main), "Missing current main SHA")
    return repo["id"], main


def current_pr(api, pr_number, head, repo_id, main):
    pr = api.request("GET", f"/pulls/{pr_number}")
    require(pr["number"] == pr_number and pr["state"] == "open"
            and pr["head"]["sha"] == head and pr["head"]["repo"]["fork"] is False
            and pr["base"]["ref"] == "main" and pr["base"]["sha"] == main
            and all(pr[ref]["repo"]["id"] == repo_id and pr[ref]["repo"]["full_name"] == api.repo
                    for ref in ("head", "base")),
            "PR identity, state, latest head or main changed")
    return pr


def successful_jobs(api, run):
    jobs = api.paginate(f"/actions/runs/{run['id']}/attempts/{run['run_attempt']}/jobs", "jobs")
    require(len(jobs) == len(REQUIRED) and {j["name"] for j in jobs} == REQUIRED.keys()
            and len({j["id"] for j in jobs}) == len(jobs), "Required verification jobs are incomplete")
    for job in jobs:
        name = job["name"]
        require(job["run_id"] == run["id"] and job["run_attempt"] == run["run_attempt"]
                and job["head_sha"] == run["head_sha"] and job["status"] == "completed"
                and job["conclusion"] == "success", f"Verification job did not succeed: {name}")
        steps = job["steps"]
        for step in REQUIRED[name]:
            matching = [s for s in steps if s["name"] == step]
            require(len(matching) == 1 and matching[0]["status"] == "completed"
                    and matching[0]["conclusion"] == "success", f"Required step did not succeed: {name}/{step}")


def verify_product_diff(base, head):
    # The PR files endpoint follows the live head. Use the exact reviewed trees.
    git("merge-base", "--is-ancestor", base, head)
    diff = git("diff", "--name-only", "-z", "--no-renames", "--no-ext-diff", "--no-textconv",
               base, head, "--")
    paths = diff.stdout.split("\0")
    require("app/build.gradle.kts" in paths, "Missing product version change")
    require(not any(path.startswith((".github/", "tools/")) for path in paths),
            "PR changes verification or delivery infrastructure")


def approved_comment(comments, run, pr_number):
    head = run["head_sha"]
    return exact_comment(comments, APPROVAL, pr_number, head, timestamp(run["created_at"]))


def require_active_approval(comments, run, pr_number, approved):
    head = run["head_sha"]
    cancellation = exact_comment(comments, CANCEL, pr_number, head)
    require(cancellation is None or cancellation[0] < approved[0], "Approval was cancelled")


def successful_run(event, run):
    require(run["run_attempt"] == event["workflow_run"]["run_attempt"] == 1
            and run["conclusion"] == event["workflow_run"]["conclusion"] == "success",
            "Verification must succeed on the original attempt")


def check_release(api, name, head, release_id):
    release = api.request("GET", f"/releases/tags/v{name}", missing=True)
    if release_id is None:
        require(release is None, "Target version already has a Release")
    else:
        require(release is not None and release.get("id") == release_id
                and release.get("target_commitish") == head,
                "Target Release changed before the final APK upload")


def inspect_select(api, event, trusted, run, pr_number, base, approval):
    head = run["head_sha"]
    successful_run(event, run)
    require(run["actor"]["login"] == "xiaqui" and run["actor"]["type"] == "User",
            "Verification actor differs")
    repo_id, main = current_main(api)
    require(repo_id == event["repository"]["id"] and main == base == trusted,
            "Verification base or trusted checkout differs from current main")
    pr = current_pr(api, pr_number, head, repo_id, main)
    require(pr["head"]["ref"] == run["head_branch"], "Verification head branch changed")
    successful_jobs(api, run)
    verify_product_diff(main, head)
    old_code, old_name = parse_version(api.contents("app/build.gradle.kts", main))
    code, name = parse_version(api.contents("app/build.gradle.kts", head))
    require(code > old_code and name != old_name, "Product version is not newer than main")
    manual = parse_request(api.contents(REQUEST, main))
    require((manual["pr"], manual["head"]) != (pr_number, head),
            "Manual delivery request already targets this PR head")
    check_release(api, name, head, None)
    return approval[1], code, name


def reservation(pr, head, approval):
    return f"<!-- appdate-auto-delivery start pr={pr} head={head} approval={approval} "


def marker_exists(comments, prefix):
    return any(is_actions_bot(item) and (item.get("body") or "").startswith(prefix) for item in comments)


def post_once(api, comments, pr, marker, message):
    if not marker_exists(comments, marker):
        api.comment(pr, marker + "\n" + message)


def delivery_run_id():
    run_id = int(os.environ["GITHUB_RUN_ID"])
    require(positive(run_id) and os.environ.get("GITHUB_RUN_ATTEMPT") == "1",
            "Delivery reruns require a new explicit issuance")
    return run_id


def output(**values):
    with open(os.environ["GITHUB_OUTPUT"], "a") as stream:
        for key, value in values.items():
            print(f"{key}={value}", file=stream)


def auto_gate(api, event, args, trusted):
    run, pr, base = run_link(api, event)
    comments = api.comments(pr)
    if args.command == "select":
        approval = approved_comment(comments, run, pr)
        if approval is None:
            print("No exact pre-run approval for this head")
            return
        try:
            if not target_label(run, pr, base):
                print("Approved head was not triggered by verify-preview")
                return
            require_active_approval(comments, run, pr, approval)
            selected = inspect_select(api, event, trusted, run, pr, base, approval)
        except (GateError, ValueError, KeyError, TypeError, AttributeError, OSError, IndexError) as error:
            post_once(api, comments, pr, f"<!-- appdate-auto-delivery stop ci={run['id']} -->",
                      f"AppDateの自動配送を停止しました。\n\nCI run: {run['id']}\n理由: {error}")
            raise
        approval_id, code, name = selected
        head = run["head_sha"]
        prefix = reservation(pr, head, approval_id)
        marker = prefix + f"ci={run['id']} run={delivery_run_id()} -->"
        if marker_exists(comments, prefix):
            print("This approval was already reserved")
            return
        api.comment(pr, marker + f"\nAppDateの自動配送を開始します。\n\nhead: `{head}`\nCI run: {run['id']}")
        output(allowed="true", pr=pr, head=head, verification_run=run["id"], approval=approval_id,
               version_code=code, version_name=name)
        return

    head = run["head_sha"]
    require((pr, head, run["id"]) == (args.pr, args.head, args.run), "Delivery selection changed")
    successful_run(event, run)
    repo_id, main = current_main(api)
    require(main == base == trusted, "Current main changed during authorization")
    current_pr(api, pr, head, repo_id, main)
    manual = parse_request(api.contents(REQUEST, main))
    require((manual["pr"], manual["head"]) != (pr, head),
            "Manual delivery request now targets this PR head")
    check_release(api, args.name, head, getattr(args, "release_id", None))
    comments = api.comments(pr)
    approved = approved_comment(comments, run, pr)
    require(approved is not None and approved[1] == args.approval,
            "Approval changed during authorization")
    require_active_approval(comments, run, pr, approved)
    prefix = reservation(pr, head, args.approval)
    marker = prefix + f"ci={run['id']} run={delivery_run_id()} -->"
    require(marker_exists(comments, marker), "Delivery reservation ownership changed")


def push_request(event, trusted, args):
    require(event["ref"] == "refs/heads/main" and event["after"] == trusted
            and not event["forced"] and not event["deleted"], "Invalid manual push envelope")
    request = parse_request(request_at(trusted))
    require((request["pr"], request["head"]) == (args.pr, args.head),
            "Manual delivery selection differs from the push request")
    return request


def manual_recheck(api, event, args, trusted):
    delivery_run_id()
    request = push_request(event, trusted, args)
    repo_id, main = current_main(api)
    require(request == parse_request(api.contents(REQUEST, main)), "Manual delivery request has changed")
    require(parse_version(api.contents("app/build.gradle.kts", args.head)) == (args.code, args.name),
            "Manual product version changed")
    current_pr(api, args.pr, args.head, repo_id, main)


def notify(api, args, manual=False):
    require(positive(args.pr) and sha(args.head), "Invalid notification target")
    comments = api.comments(args.pr)
    run_id = int(os.environ["GITHUB_RUN_ID"])
    context = f"head: `{args.head}`\n配送 run: https://github.com/{api.repo}/actions/runs/{run_id}"
    if not manual:
        require(positive(args.run) and positive(args.approval), "Invalid notification authorization")
        marker = reservation(args.pr, args.head, args.approval) + f"ci={args.run} run={run_id} -->"
        require(marker_exists(comments, marker), "Notification has no matching delivery reservation")
        context += f"\nCI run: {args.run}"
    if args.status == "success":
        url = f"https://github.com/{api.repo}/releases/tag/v{args.name}"
        require(args.url == url, "Verified Release URL does not match this delivery")
        message = f"AppDateの実機検収準備完了\n\n{context}\nRelease: {url}"
    else:
        message = f"AppDateの自動配送は完了していません。配送runで停止箇所を確認してください。\n\n{context}"
    post_once(api, comments, args.pr, f"<!-- appdate-auto-delivery result={args.status} run={run_id} -->", message)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("select")
    auto = commands.add_parser("recheck")
    manual = commands.add_parser("manual-recheck")
    notice = commands.add_parser("notify")
    for item in (auto, manual, notice):
        item.add_argument("--pr", type=int, required=True)
        item.add_argument("--head", required=True)
        item.add_argument("--code", type=int, required=True)
        item.add_argument("--name", required=True)
    auto.add_argument("--release-id", type=int)
    for item in (auto, notice):
        item.add_argument("--run", type=int, required=item is auto, default=0)
        item.add_argument("--approval", type=int, required=item is auto, default=0)
    notice.add_argument("--status", choices=("success", "failure"), required=True)
    notice.add_argument("--url", default="")
    args = parser.parse_args()
    try:
        api = GitHub(os.environ["GITHUB_REPOSITORY"], os.environ["AUTO_DELIVERY_TOKEN"],
                     os.environ["GITHUB_API_URL"])
        manual = os.environ["GITHUB_EVENT_NAME"] == "push"
        if args.command in ("select", "recheck"):
            require(not manual, "Expected automatic delivery event")
        trusted = trusted_environment("push" if manual else "workflow_run")
        event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
        if args.command == "notify":
            if manual:
                push_request(event, trusted, args)
            notify(api, args, manual=manual)
        elif args.command == "manual-recheck":
            require(manual, "Expected manual delivery push")
            manual_recheck(api, event, args, trusted)
        else:
            auto_gate(api, event, args, trusted)
    except (GateError, KeyError, ValueError, TypeError, AttributeError, OSError, IndexError,
            subprocess.CalledProcessError) as error:
        raise SystemExit(f"AppDate delivery stopped: {error}") from None


if __name__ == "__main__":
    main()
