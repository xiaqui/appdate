"""Publish one reviewed APK as a normal GitHub Release.

Only the target tag/Release is inspected. Publication is one-shot: an ambiguous
write requires inspection of that target, never an automatic overwrite or retry.
"""
import argparse
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import subprocess
import urllib.error
import urllib.parse
import urllib.request

from delivery_apk import check_signer, verify_identity


MAX_NOTES_BYTES = 8 * 1024


class ReleaseError(Exception):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def checked_url(value):
    url = urllib.parse.urlsplit(value)
    if (url.scheme != "https" or not url.hostname or url.username is not None
            or url.query or url.fragment or ".." in url.path.split("/")):
        raise ReleaseError("Expected an HTTPS service URL without credentials")
    return value.rstrip("/")


class ReleaseClient:
    def __init__(self, host, server, api_url, repository, token, source, code, name):
        if (host != "github" or not token
                or not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository)
                or any(p in (".", "..") for p in repository.split("/"))
                or not re.fullmatch(r"[0-9a-f]{40}", source)
                or type(code) is not int or not 1 <= code <= 2_147_483_647
                or not isinstance(name, str) or len(name) > 64
                or not re.fullmatch(r"[0-9][A-Za-z0-9]*(?:[._+-][A-Za-z0-9]+)*", name)):
            raise ReleaseError("Invalid release identity or destination")
        self.host, self.repo, self.token = host, repository, token
        self.server = checked_url(server)
        self.api = checked_url(api_url) + "/repos/" + repository
        self.source, self.code, self.name = source, code, name
        self.tag = f"v{name}"
        self.apk_name = f"ReleaseStore-{name}.apk"
        self.opener = urllib.request.build_opener(NoRedirect())

    def request(self, method, path, payload=None, content_type="application/json", missing=False, upload=False):
        api = self.api
        if upload and urllib.parse.urlsplit(api).hostname == "api.github.com":
            api = "https://uploads.github.com/repos/" + self.repo
        headers = {"Authorization": "token " + self.token, "Accept": "application/json"}
        if payload is not None:
            headers["Content-Type"] = content_type
        req = urllib.request.Request(api + path, data=payload, headers=headers, method=method)
        label = f"{method} {path.split('?')[0]}"
        guidance = "" if method == "GET" else "; inspect the target Release before issuing another request"
        try:
            with self.opener.open(req, timeout=120) as response:
                if response.status != (200 if method == "GET" else 201):
                    raise ReleaseError(f"{label}: unexpected HTTP {response.status}{guidance}")
                result = json.load(response)
        except urllib.error.HTTPError as error:
            if missing and error.code == 404:
                return None
            raise ReleaseError(f"{label}: HTTP {error.code}{guidance}") from None
        except (OSError, ValueError, http.client.HTTPException):
            raise ReleaseError(f"{label}: no usable response{guidance}") from None
        if not isinstance(result, dict):
            raise ReleaseError(f"{label}: expected a JSON object{guidance}")
        return result

    def tag_target(self, required=False):
        path = f"/git/ref/tags/{self.tag}"
        tag = self.request("GET", path, missing=True)
        if tag is None:
            if required:
                raise ReleaseError("Published target tag is missing; inspect the target Release")
            return
        obj = tag.get("object") or {}
        if tag.get("ref") != "refs/tags/" + self.tag:
            raise ReleaseError("Unexpected target tag reference")
        # Accept an existing annotated tag as well as a lightweight one.
        for _ in range(8):
            if obj.get("type") != "tag":
                break
            tag_sha = obj.get("sha", "")
            if not re.fullmatch(r"[0-9a-f]{40}", tag_sha):
                raise ReleaseError("Invalid annotated tag")
            obj = self.request("GET", "/git/tags/" + tag_sha).get("object") or {}
        sha = obj.get("sha") if obj.get("type") == "commit" else None
        if sha != self.source:
            raise ReleaseError("Target tag does not point to the reviewed source SHA")

    def check(self):
        info = self.request("GET", "")
        if (info.get("full_name", "").casefold() != self.repo.casefold()
                or info.get("archived") is not False):
            raise ReleaseError("Expected the current unarchived repository")
        if self.request("GET", f"/releases/tags/{self.tag}", missing=True) is not None:
            raise ReleaseError("Target Release already exists; inspect it instead of overwriting")
        self.tag_target()

    def verify_release(self, release, rid, uploaded, expected_body):
        if (release.get("id") != rid or release.get("tag_name") != self.tag
                or release.get("target_commitish") != self.source
                or release.get("draft") is not False or release.get("prerelease") is not False
                or release.get("body") != expected_body):
            raise ReleaseError("Target Release identity changed; inspect it before retrying")
        assets = release.get("assets")
        if not isinstance(assets, list) or len(assets) != len(uploaded):
            raise ReleaseError("Target Release asset list differs from this publication")
        expected = {a["name"]: a for a in uploaded}
        actual = {}
        for asset in assets:
            if not isinstance(asset, dict) or asset.get("name") not in expected or asset["name"] in actual:
                raise ReleaseError("Unexpected or duplicate Release asset")
            previous = expected[asset["name"]]
            self.verify_asset(asset, previous["name"], previous["size"], previous["_sha256"], previous["id"])
            actual[asset["name"]] = asset

    def verify_asset(self, asset, name, size, digest, aid=None):
        if (type(asset.get("id")) is not int or asset["id"] <= 0
                or (aid is not None and asset["id"] != aid)
                or asset.get("name") != name or asset.get("size") != size):
            raise ReleaseError("Uploaded asset metadata does not match the verified file")
        named = f"{self.server}/{self.repo}/releases/download/{self.tag}/{urllib.parse.quote(name, safe='+')}"
        if asset.get("state") != "uploaded" or asset.get("browser_download_url") != named:
            raise ReleaseError("Unexpected GitHub asset identity")
        if asset.get("digest") not in (None, "", "sha256:" + digest):
            raise ReleaseError("Server asset digest differs from the verified file")


def verify_apk(client, apk, build_tools, certificate):
    apk = Path(apk)
    if not 0 < apk.stat().st_size <= 128 * 1024 * 1024:
        raise ReleaseError("Invalid APK size")
    verify_identity(build_tools, apk, (client.code, client.name))
    report = subprocess.check_output([build_tools / "apksigner", "verify", "--verbose", "--print-certs",
                                      "--min-sdk-version", "23", apk], text=True)
    check_signer(report.splitlines(), certificate)
    return apk.read_bytes()


def release_notes(source):
    """Read a small regular UTF-8 blob at the reviewed commit; do not check it out."""
    reason = "cannot read the reviewed commit"
    try:
        entry = subprocess.check_output(["git", "ls-tree", "-z", source, "--", "RELEASE.md"],
                                        stderr=subprocess.DEVNULL)
        if not entry:
            reason = "file is missing"
        elif not re.fullmatch(rb"100(?:644|755) blob [0-9a-f]{40}\tRELEASE\.md\x00", entry):
            reason = "expected a regular file"
        else:
            obj = source + ":RELEASE.md"
            size = int(subprocess.check_output(["git", "cat-file", "-s", obj], stderr=subprocess.DEVNULL))
            if size > MAX_NOTES_BYTES:
                reason = "file exceeds 8192 bytes"
            else:
                data = subprocess.check_output(["git", "cat-file", "blob", obj], stderr=subprocess.DEVNULL)
                notes = data.decode("utf-8")
                if not notes.strip():
                    reason = "file is empty"
                elif len(data) != size or re.search(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]", notes):
                    reason = "file contains invalid data"
                else:
                    return notes
    except UnicodeDecodeError:
        reason = "file is not UTF-8"
    except (OSError, ValueError, subprocess.CalledProcessError):
        pass
    print(f"RELEASE.md omitted: {reason}")
    return None


def publish(client, apk, build_tools, certificate, authorize=None):
    data = verify_apk(client, apk, build_tools, certificate)
    digest = hashlib.sha256(data).hexdigest()
    client.check()
    body = f"Source: {client.source}\n\nPackage: jp.xiaqui.artifact.store.preview\nVersion code: {client.code}\n\nAPK SHA-256: {digest}\n"
    notes = release_notes(client.source)
    if notes is not None:
        body += "\n## リリースノート\n\n" + notes
    if authorize is not None:
        authorize(None)
    release = client.request("POST", "/releases", json.dumps({
        "tag_name": client.tag, "target_commitish": client.source, "name": f"AppDate {client.name}",
        "body": body, "draft": False, "prerelease": False,
    }).encode())
    rid = release.get("id")
    if type(rid) is not int or rid <= 0:
        raise ReleaseError("Invalid created Release ID; inspect the target before retrying")
    client.verify_release(release, rid, [], body)
    uploaded = []
    # Attach the checksum first; AppDate ignores a Release until its APK exists.
    for name, contents in (("SHA256SUMS", f"{digest}  {client.apk_name}\n".encode()), (client.apk_name, data)):
        client.tag_target(required=True)
        client.verify_release(client.request("GET", f"/releases/{rid}"), rid, uploaded, body)
        if name == client.apk_name and authorize is not None:
            authorize(rid)
        content_type = "application/octet-stream"
        payload = contents
        asset = client.request("POST", f"/releases/{rid}/assets?name={urllib.parse.quote(name)}",
                               payload, content_type, upload=True)
        item_digest = hashlib.sha256(contents).hexdigest()
        client.verify_asset(asset, name, len(contents), item_digest)
        aid = asset["id"]
        path = f"/releases/assets/{aid}"
        metadata = client.request("GET", path)
        client.verify_asset(metadata, name, len(contents), item_digest, aid)
        if any(a["id"] == aid for a in uploaded):
            raise ReleaseError("Duplicate or changed upload identity; inspect the target Release")
        uploaded.append(dict(metadata, _sha256=item_digest))
    client.verify_release(client.request("GET", f"/releases/tags/{client.tag}"), rid, uploaded, body)
    client.tag_target(required=True)
    print(f"Published {client.tag} from {client.source}\nAPK: {client.apk_name}\nSHA-256: {digest}")
    return digest


def from_environment(host):
    if (os.environ.get("GITHUB_REF") != "refs/heads/main"
            or os.environ.get("GITHUB_EVENT_NAME") not in ("push", "workflow_run")):
        raise ReleaseError("Release requires the trusted main delivery workflow")
    server = os.environ["GITHUB_SERVER_URL"]
    api = os.environ.get("GITHUB_API_URL", "https://api.github.com")
    return ReleaseClient(host, server, api, os.environ["GITHUB_REPOSITORY"], os.environ["RELEASE_TOKEN"],
                         os.environ["SOURCE_SHA"], int(os.environ["VERSION_CODE"]), os.environ["VERSION_NAME"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("check", "publish"))
    parser.add_argument("host", choices=("github",))
    parser.add_argument("--apk", type=Path)
    args = parser.parse_args()
    try:
        client = from_environment(args.host)
        if args.command == "check":
            client.check()
        else:
            if args.apk is None:
                parser.error("publish requires --apk")
            sdk = os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]
            publish(client, args.apk, Path(sdk) / "build-tools/35.0.0",
                    os.environ["EXPECTED_SIGNER_SHA256"],
                    authorize=lambda rid: subprocess.run(
                        ["bash", "tools/delivery_recheck.sh"] + ([str(rid)] if rid is not None else []), check=True))
            if os.environ.get("GITHUB_OUTPUT"):
                with open(os.environ["GITHUB_OUTPUT"], "a") as output:
                    print(f"release_url={client.server}/{client.repo}/releases/tag/{client.tag}", file=output)
    except (ReleaseError, KeyError, ValueError, OSError, subprocess.CalledProcessError) as error:
        raise SystemExit(f"Delivery stopped: {error}") from None


if __name__ == "__main__":
    main()
