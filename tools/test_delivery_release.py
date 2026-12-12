"""Reuse the loopback HTTPS publication fixture; no external service or real key."""
import hashlib
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import os
from pathlib import Path
import socket
import ssl
import subprocess
import tempfile
import threading
import unittest
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

from delivery_release import MAX_NOTES_BYTES, ReleaseClient, ReleaseError, from_environment, publish, release_notes


SHA = "a" * 40
TOKEN = "fixture-token"
SIGNER = "ab" * 32
REPO = "fixture/appdate"


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def respond(self, status, payload, headers=None):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        for key, value in (headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(json.dumps(payload).encode())

    def handle_request(self):
        f = self.server.fixture
        url = urlsplit(self.path)
        path = url.path.removeprefix(f.api_path)
        f.calls.append((self.command, path))
        if (not url.path.startswith(f.api_path) or self.headers.get("Authorization") != "token " + TOKEN
                or self.headers.get("Accept") != "application/json"):
            self.respond(401, {})
            return
        if f.error_at == (self.command, path):
            self.respond(f.error_status, {})
        elif self.command == "GET" and path == "":
            if f.redirect:
                self.respond(302, {}, {"Location": f.server_url + "/unexpected"})
            else:
                self.respond(200, f.repo_info)
        elif self.command == "GET" and path in (f"/releases/tags/{f.tag}", "/releases/11"):
            self.respond(200 if f.release else 404,
                         dict(f.release, assets=list(f.assets.values())) | f.release_override if f.release else {})
        elif self.command == "GET" and path == f"/git/ref/tags/{f.tag}":
            tag = {"ref": "refs/tags/" + f.tag, "object": {"type": "commit", "sha": f.tag_sha}}
            self.respond(200 if f.tag_sha else 404, tag)
        elif self.command == "POST" and path == "/releases":
            if f.release:
                self.respond(422, {})
                return
            f.release = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            f.release.update(id=11, assets=[])
            f.tag_sha = f.release["target_commitish"]
            if f.drop_create_response:
                self.connection.shutdown(socket.SHUT_RDWR)
            else:
                self.respond(201, f.release | f.create_override)
        elif self.command == "POST" and path == "/releases/11/assets":
            name, = parse_qs(url.query)["name"]
            payload = self.rfile.read(int(self.headers["Content-Length"]))
            if self.headers["Content-Type"] != "application/octet-stream":
                self.respond(400, {})
                return
            aid = len(f.assets) + 1
            f.contents[name] = payload
            metadata = {"id": aid, "name": name, "size": len(payload)}
            metadata.update(state="uploaded", digest="sha256:" + hashlib.sha256(payload).hexdigest(),
                            browser_download_url=f.server_url + f"/{REPO}/releases/download/{f.tag}/{name}")
            f.assets[name] = metadata
            self.respond(201, metadata | f.asset_override)
        elif self.command == "GET" and (path.startswith("/releases/11/assets/") or path.startswith("/releases/assets/")):
            aid = int(path.rsplit("/", 1)[-1])
            asset = next((a for a in f.assets.values() if a["id"] == aid), None)
            self.respond(200 if asset else 404, (asset | f.asset_override) if asset else {})
        else:
            # This deliberately rejects attachment bytes, global history, PATCH and DELETE.
            self.respond(405, {})

    do_GET = handle_request
    do_POST = handle_request
    do_PATCH = handle_request
    do_DELETE = handle_request


class ReleaseServer:
    """Shared by real-APK E2E and focused publisher tests."""
    def __init__(self, host, sha=SHA, code=4, name="0.3.2"):
        self.host, self.sha, self.code, self.name = host, sha, code, name
        self.tag = f"v{name}"
        self.tag_sha = None
        self.release = None
        self.assets, self.contents, self.calls = {}, {}, []
        self.repo_info = dict(private=True, mirror=True, has_releases=True, archived=False, full_name=REPO)
        self.redirect = self.drop_create_response = self.duplicate_uuid = False
        self.error_at, self.error_status = None, 500
        self.create_override, self.release_override, self.asset_override = {}, {}, {}

    def __enter__(self):
        self.folder = tempfile.TemporaryDirectory()
        root = Path(self.folder.name)
        self.cert = root / "cert.pem"
        key = root / "key.pem"
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
                        "-subj", "/CN=localhost", "-addext", "subjectAltName=IP:127.0.0.1",
                        "-keyout", key, "-out", self.cert], check=True, capture_output=True)
        tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        tls.load_cert_chain(self.cert, key)
        self.server = HTTPServer(("127.0.0.1", 0), Handler)
        self.server.socket = tls.wrap_socket(self.server.socket, server_side=True)
        self.server.fixture = self
        self.server_url = f"https://127.0.0.1:{self.server.server_port}/service"
        self.api_url = self.server_url + "/api/v3"
        self.api_path = urlsplit(self.api_url).path + "/repos/" + REPO
        self.thread = threading.Thread(target=self.server.serve_forever, kwargs={"poll_interval": 0.01}, daemon=True)
        self.thread.start()
        return self

    def __exit__(self, *args):
        self.server.shutdown()
        self.thread.join()
        self.server.server_close()
        self.folder.cleanup()

    @property
    def env(self):
        return dict(SSL_CERT_FILE=str(self.cert), GITHUB_SERVER_URL=self.server_url, GITHUB_API_URL=self.api_url,
                    GITHUB_REPOSITORY=REPO, GITHUB_REF="refs/heads/main", GITHUB_EVENT_NAME="push",
                    GITHUB_SHA="b" * 40, SOURCE_SHA=self.sha, VERSION_CODE=str(self.code), VERSION_NAME=self.name,
                    RELEASE_TOKEN=TOKEN, EXPECTED_SIGNER_SHA256=SIGNER, NO_PROXY="127.0.0.1", no_proxy="127.0.0.1")

    def client(self):
        return ReleaseClient(self.host, self.server_url, self.api_url, REPO, TOKEN, self.sha, self.code, self.name)


class PublicationTest(unittest.TestCase):
    def publish(self, fixture):
        with patch.dict(os.environ, fixture.env), patch("delivery_release.verify_apk", return_value=b"signed APK fixture"):
            return publish(fixture.client(), Path("fixture.apk"), Path("unused-build-tools"), SIGNER)

    def test_publish_normal_release_with_reviewed_source_and_apk_last(self):
        for host in ("github",):
            with self.subTest(host=host), ReleaseServer(host) as f:
                digest = self.publish(f)
                self.assertEqual(f.tag_sha, SHA)
                self.assertEqual(f.release["target_commitish"], SHA)
                self.assertIn("Source: " + SHA, f.release["body"])
                self.assertNotIn("b" * 40, f.release["body"])
                self.assertIs(f.release["draft"], False)
                self.assertIs(f.release["prerelease"], False)
                self.assertEqual(list(f.contents), ["SHA256SUMS", "ReleaseStore-0.3.2.apk"])
                self.assertEqual(f.contents["SHA256SUMS"], f"{digest}  ReleaseStore-0.3.2.apk\n".encode())
                self.assertFalse(any("/attachments/" in p or m in ("PATCH", "DELETE") for m, p in f.calls))
                self.assertFalse(any(p in ("/releases", "/actions/runs") and m == "GET" for m, p in f.calls))

    def test_same_version_existing_release_blocks_both_same_and_different_source(self):
        with ReleaseServer("github") as f:
            self.publish(f)
            first = dict(f.contents)
            for sha in (SHA, "c" * 40):
                f.sha = sha
                with self.assertRaisesRegex(ReleaseError, "already exists"):
                    self.publish(f)
            self.assertEqual(f.contents, first)
            self.assertEqual(sum(m == "POST" and p == "/releases" for m, p in f.calls), 1)

    def test_matching_existing_tag_without_release_is_reusable(self):
        for host in ("github",):
            with self.subTest(host=host), ReleaseServer(host) as f:
                f.tag_sha = SHA
                self.publish(f)
                self.assertEqual(f.tag_sha, SHA)

    def test_different_existing_tag_blocks_before_publication(self):
        with ReleaseServer("github") as f:
            f.tag_sha = "c" * 40
            with self.assertRaisesRegex(ReleaseError, "reviewed source"):
                self.publish(f)
            self.assertFalse(any(m == "POST" for m, _ in f.calls))

    def test_invalid_apk_does_not_create_tag_or_release(self):
        with ReleaseServer("github") as f, patch.dict(os.environ, f.env):
            with patch("delivery_release.verify_apk", side_effect=ValueError("bad APK")), self.assertRaises(ValueError):
                publish(f.client(), Path("invalid"), Path("tools"), SIGNER)
            self.assertIsNone(f.release)
            self.assertIsNone(f.tag_sha)
            self.assertEqual(f.calls, [])
            self.publish(f)

    def test_ambiguous_create_is_not_retried_and_later_request_stops(self):
        with ReleaseServer("github") as f:
            f.drop_create_response = True
            with self.assertRaisesRegex(ReleaseError, "inspect the target"):
                self.publish(f)
            self.assertIsNotNone(f.release)
            with self.assertRaisesRegex(ReleaseError, "already exists"):
                self.publish(f)
            self.assertEqual(sum(m == "POST" and p == "/releases" for m, p in f.calls), 1)

    def test_missing_asset_upload_is_not_retried_or_deleted(self):
        with ReleaseServer("github") as f:
            f.error_at = ("POST", "/releases/11/assets")
            with self.assertRaisesRegex(ReleaseError, "HTTP 500"):
                self.publish(f)
            self.assertEqual(sum(m == "POST" and p.endswith("/assets") for m, p in f.calls), 1)
            self.assertFalse(any(m == "DELETE" for m, _ in f.calls))
            self.assertIsNotNone(f.release)

    def test_bad_upload_metadata_stops_before_apk(self):
        for override in ({"size": 1}, {"digest": "sha256:" + "f" * 64}, {"id": 0}):
            with self.subTest(override=override), ReleaseServer("github") as f:
                f.asset_override = override
                with self.assertRaises(ReleaseError):
                    self.publish(f)
                self.assertEqual(list(f.contents), ["SHA256SUMS"])

    def test_publication_flags_and_source_are_checked(self):
        for override in ({"prerelease": True}, {"draft": True}, {"target_commitish": "b" * 40}, {"body": "Source: " + "b" * 40}):
            with self.subTest(override=override), ReleaseServer("github") as f:
                f.create_override = override
                with self.assertRaisesRegex(ReleaseError, "Release identity"):
                    self.publish(f)
                self.assertEqual(f.contents, {})

    def test_redirect_does_not_forward_token(self):
        with ReleaseServer("github") as f:
            f.redirect = True
            with self.assertRaisesRegex(ReleaseError, "HTTP 302"):
                self.publish(f)
            self.assertEqual(f.calls, [("GET", "")])

    def test_check_only_never_writes(self):
        with ReleaseServer("github") as f, patch.dict(os.environ, f.env):
            from_environment("github").check()
            self.assertTrue(all(m == "GET" for m, _ in f.calls))

    def test_environment_separates_trigger_main_from_source_and_rejects_other_events(self):
        with ReleaseServer("github") as f, patch.dict(os.environ, f.env):
            self.assertEqual(from_environment("github").source, SHA)
            for update in ({"GITHUB_REF": "refs/heads/product"}, {"GITHUB_EVENT_NAME": "workflow_dispatch"}):
                with patch.dict(os.environ, update), self.assertRaisesRegex(ReleaseError, "trusted main"):
                    from_environment("github")

    def test_gate_rechecks_before_the_first_public_write(self):
        with ReleaseServer("github") as f, patch.dict(os.environ, f.env):
            with patch("delivery_release.verify_apk", return_value=b"APK"):
                def stopped(release_id):
                    raise ReleaseError("Approval was cancelled")

                with self.assertRaisesRegex(ReleaseError, "cancelled"):
                    publish(f.client(), Path("test.apk"), Path("tools"), SIGNER, authorize=stopped)
                self.assertFalse(any(method == "POST" for method, _ in f.calls))

    def test_cancellation_before_apk_preserves_checksum_only_and_stops(self):
        with ReleaseServer("github") as f, patch.dict(os.environ, f.env):
            with patch("delivery_release.verify_apk", return_value=b"APK"):
                def authorize(release_id):
                    if release_id is not None:
                        raise ReleaseError("Approval was cancelled")

                with self.assertRaisesRegex(ReleaseError, "cancelled"):
                    publish(f.client(), Path("test.apk"), Path("tools"), SIGNER, authorize=authorize)
                self.assertEqual(list(f.contents), ["SHA256SUMS"])

    def test_reviewed_git_blob_is_transferred_as_data_and_verified(self):
        with tempfile.TemporaryDirectory() as folder:
            tree = Path(folder)
            subprocess.run(["git", "init", "-q", tree], check=True)
            notes = '## Version 0.3.2\n変更内容「日本語」 \u2603 `$(touch unsafe)`\n\n- 実機検収: "更新"\n'
            path = tree / "RELEASE.md"
            path.write_bytes(notes.encode("utf-8"))
            self.git_commit(tree)
            approved = subprocess.check_output(["git", "-C", tree, "rev-parse", "HEAD"], text=True).strip()
            path.write_text("Other revision", encoding="utf-8")
            self.git_commit(tree)
            with ReleaseServer("github", sha=approved) as f, patch.dict(os.environ, GIT_DIR=str(tree / ".git")):
                digest = self.publish(f)
                expected = (f"Source: {approved}\n\nPackage: jp.xiaqui.artifact.store.preview\n"
                            f"Version code: 4\n\nAPK SHA-256: {digest}\n"
                            f"\n## リリースノート\n\n{notes}")
                self.assertEqual(f.release["body"], expected)
                self.assertFalse((tree / "unsafe").exists())
                f.release_override = {"body": expected.replace("変更内容", "変造")}
                with patch.dict(os.environ, f.env), self.assertRaisesRegex(ReleaseError, "Release identity"):
                    f.client().verify_release(f.client().request("GET", "/releases/11"), 11,
                                              list(f.assets.values()), expected)

    def test_missing_empty_invalid_large_and_non_regular_notes_are_omitted(self):
        with tempfile.TemporaryDirectory() as folder:
            tree = Path(folder)
            subprocess.run(["git", "init", "-q", tree], check=True)
            path = tree / "RELEASE.md"
            for data in (None, b" \n", b"invalid \xff", b"binary\x00", b"a" * (MAX_NOTES_BYTES + 1), "link"):
                with self.subTest(data=data if not isinstance(data, bytes) else len(data)):
                    path.unlink(missing_ok=True)
                    if data == "link":
                        path.symlink_to("outside")
                    elif data is not None:
                        path.write_bytes(data)
                    self.git_commit(tree)
                    source = subprocess.check_output(["git", "-C", tree, "rev-parse", "HEAD"], text=True).strip()
                    with patch.dict(os.environ, GIT_DIR=str(tree / ".git")):
                        self.assertIsNone(release_notes(source))
                        if data == b"invalid \xff":
                            with ReleaseServer("github", sha=source) as f:
                                self.publish(f)
                                self.assertNotIn("リリースノート", f.release["body"])
            with patch.dict(os.environ, GIT_DIR=str(tree / ".git")):
                self.assertIsNone(release_notes(SHA))

    @staticmethod
    def git_commit(tree):
        subprocess.run(["git", "-C", tree, "add", "-A"], check=True)
        subprocess.run(["git", "-C", tree, "-c", "user.name=Fixture", "-c", "user.email=fixture@example.test",
                        "commit", "-qm", "Fixture", "--allow-empty"], check=True)

    def test_github_public_repo_is_supported(self):
        with ReleaseServer("github") as f:
            f.repo_info.update(private=False, mirror=False)
            self.publish(f)


if __name__ == "__main__":
    unittest.main()
