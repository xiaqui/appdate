"""API fixtures for the reviewed AppDate delivery boundary."""
import copy
import json
import os
import subprocess
import tempfile
import unittest
from argparse import Namespace
from pathlib import Path
from unittest.mock import patch

import auto_delivery as gate

HEAD, BASE, OTHER = "a" * 40, "b" * 40, "c" * 40
PR, RUN, REPO, WORKFLOW = 26, 48108997004, 1455284319, 440654689
OWNER = {"login": "xiaqui", "type": "User"}
BOT = {"login": "github-actions[bot]", "type": "Bot"}
BEFORE = "2026-12-12T00:00:00Z"
START = "2026-12-12T00:00:01Z"
AFTER = "2026-12-12T00:00:02Z"


def comment(command=gate.APPROVAL, created=BEFORE, updated=None, user=OWNER, cid=11):
    return {"id": cid, "user": user, "created_at": created, "updated_at": updated or created,
            "body": f"{command}\npr={PR}\nhead={HEAD}"}


class Fixture:
    # GitHub AppDate #25 confirms the real workflow ID, names and run_attempt/job
    # schema. The open labeled PR and renamed steps model the new workflow.
    repo = "xiaqui/appdate"

    def __init__(self):
        repo = {"id": REPO, "full_name": self.repo, "fork": False, "default_branch": "main", "archived": False}
        head = {"ref": "work/product", "sha": HEAD, "repo": repo.copy()}
        base = {"ref": "main", "sha": BASE, "repo": repo.copy()}
        run_name = f"AppDate keyless pull_request labeled label=verify-preview pr={PR} head={HEAD} base={BASE}"
        run = {"id": RUN, "name": run_name, "workflow_id": WORKFLOW, "path": gate.WORKFLOW_PATH,
               "run_attempt": 1, "event": "pull_request", "status": "completed", "conclusion": "success",
               "head_sha": HEAD, "head_branch": head["ref"], "created_at": START, "actor": OWNER.copy(),
               "repository": repo.copy(), "head_repository": repo.copy(),
               "pull_requests": [{"number": PR, "head": copy.deepcopy(head), "base": copy.deepcopy(base)}],
               "display_title": run_name}
        self.event = {"action": "completed", "repository": repo.copy(), "workflow_run": copy.deepcopy(run)}
        self.run_path = f"/actions/runs/{RUN}"
        self.pr_path = f"/pulls/{PR}"
        self.jobs_path = self.run_path + "/attempts/1/jobs"
        self.changed_paths = ["app/build.gradle.kts"]
        self.comments_path = f"/issues/{PR}/comments"
        self.manual = {"pr": 25, "head": OTHER, "host": "github", "issued": "earlier"}
        self.data = {
            "": repo, self.run_path: run,
            "/actions/workflows/keyless-check.yml": {"id": WORKFLOW, "name": gate.WORKFLOW_NAME,
                                                    "path": gate.WORKFLOW_PATH},
            "/branches/main": {"commit": {"sha": BASE}},
            self.pr_path: {"number": PR, "head": head, "base": base, "state": "open", "changed_files": 1},
            self.comments_path: [comment()],
            self.jobs_path: [
                {"id": i, "name": name, "run_id": RUN, "head_sha": HEAD, "run_attempt": 1,
                 "status": "completed", "conclusion": "success",
                 "steps": [{"name": step, "status": "completed", "conclusion": "success"}
                           for step in sorted(steps)]}
                for i, (name, steps) in enumerate(gate.REQUIRED.items(), 1)],
        }
        self.release = None
        self.posts = []
        self.denied_path = None
        self.post_error = None
        self.head_version = "versionCode = 31\nversionName = \"0.9.14\""

    def request(self, method, path, missing=False):
        if path == self.denied_path:
            raise gate.GateError("HTTP 403")
        if path == "/releases/tags/v0.9.14" and missing:
            return self.release
        return self.data[path]

    def contents(self, path, ref):
        if path == gate.REQUEST and ref == BASE:
            return json.dumps(self.manual)
        if (path, ref) == ("app/build.gradle.kts", BASE):
            return "versionCode = 30\nversionName = \"0.9.13\""
        if (path, ref) == ("app/build.gradle.kts", HEAD):
            return self.head_version
        raise gate.GateError("Missing file")

    def paginate(self, path, field=None):
        if path == self.denied_path:
            raise gate.GateError("No usable response")
        if path == self.jobs_path:
            assert field == "jobs"
        return copy.deepcopy(self.data[path])

    def comments(self, pr):
        assert pr == PR
        return self.paginate(self.comments_path)

    def comment(self, pr, body):
        assert pr == PR
        if self.post_error:
            raise gate.GateError(self.post_error)
        self.posts.append(body)
        self.data[self.comments_path].append({"body": body, "user": BOT})


class TestGate(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.output = Path(folder.name) / "output"
        self.output.touch()
        env = patch.dict(os.environ, GITHUB_OUTPUT=str(self.output), GITHUB_RUN_ID="500",
                         GITHUB_RUN_ATTEMPT="1")
        env.start()
        self.addCleanup(env.stop)
        self.api = Fixture()
        self.select = Namespace(command="select")
        self.recheck = Namespace(command="recheck", pr=PR, run=RUN, head=HEAD,
                                 approval=11, code=31, name="0.9.14")
        self.notice = Namespace(**(vars(self.recheck) | {"status": "success"}))

    def run_gate(self, args=None):
        diff = Namespace(stdout="\0".join(self.api.changed_paths) + "\0")
        with patch.object(gate, "git", return_value=diff):
            gate.auto_gate(self.api, self.api.event, args or self.select, BASE)

    def test_real_job_schema_and_normal_authorization(self):
        self.run_gate()
        self.assertIn(f"head={HEAD}\nverification_run={RUN}", self.output.read_text())
        self.assertIn("approval=11 ci=48108997004 run=500", self.api.posts[0])
        self.run_gate(self.recheck)
        gate.notify(self.api, self.notice)
        self.assertIn("AppDateの実機検収準備完了", self.api.posts[1])
        self.assertIn(f"https://github.com/{self.api.repo}/releases/tag/v0.9.14", self.api.posts[1])
        gate.notify(self.api, self.notice)
        self.assertEqual(len(self.api.posts), 2)

    def test_manual_notification_uses_canonical_release_url(self):
        gate.notify(self.api, self.notice, manual=True)
        self.assertIn("AppDateの実機検収準備完了", self.api.posts[0])
        self.assertIn(f"https://github.com/{self.api.repo}/releases/tag/v0.9.14", self.api.posts[0])
        self.assertNotIn("CI run:", self.api.posts[0])

    def test_every_required_job_and_step_must_pass(self):
        for index, job in enumerate(self.api.data[self.api.jobs_path]):
            for condition in ("failure", "skipped", "cancelled", "missing"):
                with self.subTest(job=job["name"], condition=condition):
                    api = Fixture()
                    jobs = api.data[api.jobs_path]
                    if condition == "missing":
                        del jobs[index]
                    else:
                        jobs[index]["conclusion"] = condition
                    with self.assertRaisesRegex(gate.GateError, "job"):
                        gate.successful_jobs(api, api.data[api.run_path])
            for index_step, step in enumerate(job["steps"]):
                for condition in ("failure", "skipped", "missing", "duplicate"):
                    with self.subTest(job=job["name"], step=step["name"], condition=condition):
                        api = Fixture()
                        steps = api.data[api.jobs_path][index]["steps"]
                        if condition == "missing":
                            del steps[index_step]
                        elif condition == "duplicate":
                            steps.append(steps[index_step].copy())
                        else:
                            steps[index_step]["conclusion"] = condition
                        with self.assertRaisesRegex(gate.GateError, "step"):
                            gate.successful_jobs(api, api.data[api.run_path])

    def test_run_identity_mismatches(self):
        for field, value in {
            "id": RUN + 1, "head_sha": OTHER, "path": ".github/workflows/other.yml",
            "workflow_id": WORKFLOW + 1, "event": "workflow_dispatch", "pull_requests": [],
            "head_repository": {"id": REPO + 1},
        }.items():
            with self.subTest(field=field):
                self.api = Fixture()
                self.api.data[self.api.run_path][field] = value
                with self.assertRaises(gate.GateError):
                    self.run_gate()
                self.assertFalse(self.api.posts)
        self.assertEqual(self.output.read_text(), "")

    def test_display_title_selects_only_verify_preview(self):
        run = self.api.data[self.api.run_path]
        self.assertEqual(run["name"], run["display_title"])
        self.assertNotEqual(run["name"], gate.WORKFLOW_NAME)
        self.run_gate()

        # REST run/envelope names are presentation fields. The fixed workflow
        # identity and exact display_title remain the authorization evidence.
        self.api = Fixture()
        self.api.data[self.api.run_path]["name"] = "different presentation"
        self.api.event["workflow_run"]["name"] = "another presentation"
        self.api.event["workflow_run"]["display_title"] = "another presentation"
        self.run_gate()

        self.output.write_text("")
        self.api = Fixture()
        run = self.api.data[self.api.run_path]
        run["display_title"] = run["display_title"].replace("verify-preview", "unrelated-label")
        self.api.data[self.api.comments_path].append(
            comment(command=gate.CANCEL, created=AFTER, cid=12))
        self.run_gate()
        self.assertFalse(self.api.posts)
        self.assertEqual(self.output.read_text(), "")

        self.api = Fixture()
        self.api.data[self.api.run_path]["display_title"] = "malformed"
        with self.assertRaisesRegex(gate.GateError, "display title"):
            self.run_gate()
        self.assertIn("停止", self.api.posts[0])

        self.output.write_text("")
        self.api = Fixture()
        self.api.data[self.api.comments_path] = []
        self.api.data[self.api.run_path]["display_title"] = "malformed"
        self.run_gate()
        self.assertFalse(self.api.posts)

    def test_stale_base_head_closed_and_fork(self):
        for field in ("base", "head", "state", "fork", "main", "title"):
            with self.subTest(field=field):
                self.api = Fixture()
                pr = self.api.data[self.api.pr_path]
                if field in ("base", "head"):
                    pr[field]["sha"] = OTHER
                elif field == "state":
                    pr["state"] = "closed"
                elif field == "fork":
                    pr["head"]["repo"]["fork"] = True
                elif field == "main":
                    self.api.data["/branches/main"]["commit"]["sha"] = OTHER
                else:
                    self.api.data[self.api.run_path]["display_title"] += " changed"
                with self.assertRaises(gate.GateError):
                    self.run_gate()
                self.assertIn("停止", self.api.posts[0])
        self.assertEqual(self.output.read_text(), "")

    def test_approval_requires_exact_body_unedited_user_before_start(self):
        for comments in ([], [comment(user={"login": "other", "type": "User"})],
                         [comment(user={"login": "xiaqui", "type": "Bot"})],
                         [comment(updated=AFTER)], [comment(created=START)], [comment(created=AFTER)],
                         [dict(comment(), body=comment()["body"] + "\n")]):
            self.api = Fixture()
            self.api.data[self.api.comments_path] = comments
            self.run_gate()
            self.assertFalse(self.api.posts)
        self.assertEqual(self.output.read_text(), "")

    def test_recheck_stops_after_cancellation_and_lost_reservation(self):
        self.run_gate()
        comments = self.api.data[self.api.comments_path]
        comments.append(comment(command=gate.CANCEL, created=AFTER, cid=12))
        with self.assertRaisesRegex(gate.GateError, "cancelled"):
            self.run_gate(self.recheck)
        comments.pop()
        comments[1]["user"] = OWNER
        with self.assertRaisesRegex(gate.GateError, "reservation"):
            self.run_gate(self.recheck)

    def test_cancellation_arriving_during_recheck_is_observed(self):
        self.run_gate()
        latest = self.api.comments(PR) + [comment(command=gate.CANCEL, created=AFTER, cid=12)]
        with patch.object(self.api, "comments", return_value=latest):
            with self.assertRaisesRegex(gate.GateError, "cancelled"):
                self.run_gate(self.recheck)

    def test_recheck_does_not_repeat_fixed_diff_versions_or_job_steps(self):
        self.run_gate()
        self.api.denied_path = self.api.jobs_path
        self.api.changed_paths = [gate.WORKFLOW_PATH]
        self.api.head_version = "not a static version"
        self.run_gate(self.recheck)

    def test_final_apk_gate_only_accepts_release_created_by_this_publication(self):
        self.run_gate()
        self.api.release = {"id": 23, "target_commitish": HEAD}
        self.recheck.release_id = 23
        self.run_gate(self.recheck)
        self.api.release["id"] = 24
        with self.assertRaisesRegex(gate.GateError, "Target Release changed"):
            self.run_gate(self.recheck)

    def test_existing_release_manual_request_and_infrastructure_changes(self):
        for case in ("release", "manual", "workflow", "rename", "tools", "base-only", "unchanged"):
            with self.subTest(case=case):
                self.api = Fixture()
                paths = self.api.changed_paths
                if case == "release":
                    self.api.release = {"id": 5}
                elif case == "manual":
                    self.api.manual.update(pr=PR, head=HEAD)
                elif case in ("workflow", "rename", "tools"):
                    new = "tools/delivery_release.py" if case == "tools" else gate.WORKFLOW_PATH
                    paths.append(new)
                    if case == "rename":
                        paths.append("docs/old.txt")
                elif case == "base-only":
                    paths[0] = "tools/auto_delivery.py"
                else:
                    self.api.head_version = 'versionCode = 30\nversionName = "0.9.13"'
                with self.assertRaises(gate.GateError):
                    self.run_gate()
        self.assertEqual(self.output.read_text(), "")

    def test_duplicate_reservation_and_attempt_boundaries(self):
        self.run_gate()
        self.api.event["workflow_run"]["id"] = RUN + 1
        self.api.data[f"/actions/runs/{RUN + 1}"] = dict(self.api.data[self.api.run_path], id=RUN + 1)
        self.api.data[f"/actions/runs/{RUN + 1}/attempts/1/jobs"] = [
            dict(j, run_id=RUN + 1) for j in self.api.data[self.api.jobs_path]]
        with patch.dict(os.environ, GITHUB_RUN_ID="501"):
            self.run_gate()
        self.assertEqual(len(self.api.posts), 1)
        with patch.dict(os.environ, GITHUB_RUN_ATTEMPT="2"):
            with self.assertRaisesRegex(gate.GateError, "reruns"):
                self.run_gate()
        self.api.data[f"/actions/runs/{RUN + 1}"]["run_attempt"] = 2
        self.api.event["workflow_run"]["run_attempt"] = 2
        with self.assertRaisesRegex(gate.GateError, "original attempt"):
            self.run_gate()

    def test_recheck_stops_for_manual_request_new_main_and_wrong_run(self):
        self.run_gate()
        self.api.manual.update(pr=PR, head=HEAD)
        with self.assertRaisesRegex(gate.GateError, "Manual delivery"):
            self.run_gate(self.recheck)
        self.api.manual.update(pr=25, head=OTHER)
        with patch.dict(os.environ, GITHUB_RUN_ID="501"):
            with self.assertRaisesRegex(gate.GateError, "reservation"):
                self.run_gate(self.recheck)
        self.api.data["/branches/main"]["commit"]["sha"] = OTHER
        with self.assertRaisesRegex(gate.GateError, "Current main"):
            self.run_gate(self.recheck)

    def test_manual_must_still_target_latest_issued_request(self):
        self.api.manual.update(pr=PR, head=HEAD)
        event = {"ref": "refs/heads/main", "after": BASE, "forced": False, "deleted": False}
        with patch.object(gate, "request_at", return_value=json.dumps(self.api.manual)):
            gate.manual_recheck(self.api, event, self.recheck, BASE)
            self.api.manual["issued"] = "superseded"
            with self.assertRaisesRegex(gate.GateError, "request has changed"):
                gate.manual_recheck(self.api, event, self.recheck, BASE)

    def test_read_and_write_failures_do_not_authorize(self):
        self.api.denied_path = self.api.jobs_path
        with self.assertRaisesRegex(gate.GateError, "No usable response"):
            self.run_gate()
        self.api.denied_path = self.api.pr_path
        with self.assertRaisesRegex(gate.GateError, "HTTP 403"):
            self.run_gate()
        self.api.denied_path = None
        self.api.post_error = "HTTP 403"
        with self.assertRaisesRegex(gate.GateError, "HTTP 403"):
            self.run_gate()
        self.assertEqual(self.output.read_text(), "")

    def test_failed_delivery_and_notification_failure(self):
        self.run_gate()
        self.notice.status = "failure"
        gate.notify(self.api, self.notice)
        self.assertIn("完了していません", self.api.posts[-1])
        self.assertNotIn("実機検収準備完了", self.api.posts[-1])
        self.notice.status = "success"
        self.api.post_error = "HTTP 403"
        with self.assertRaisesRegex(gate.GateError, "HTTP 403"):
            gate.notify(self.api, self.notice)


class TestExactTrees(unittest.TestCase):
    def test_fixed_sha_diff_rejects_removed_workflow_even_after_live_head_changes(self):
        with tempfile.TemporaryDirectory() as root:
            def git(*args):
                return subprocess.check_output(["git", "-C", root, *args], text=True).strip()

            git("init", "-q")
            git("config", "user.name", "Fixture")
            git("config", "user.email", "fixture@example.test")
            tree = Path(root)
            for name in (gate.WORKFLOW_PATH, "app/build.gradle.kts"):
                file = tree / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text("base")
            git("add", ".")
            git("commit", "-qm", "Base")
            base = git("rev-parse", "HEAD")
            (tree / "app/build.gradle.kts").write_text("next")
            git("mv", gate.WORKFLOW_PATH, "old-workflow.txt")
            git("commit", "-qam", "Unauthorized infrastructure removal")
            reviewed = git("rev-parse", "HEAD")
            git("mv", "old-workflow.txt", gate.WORKFLOW_PATH)
            git("commit", "-qm", "Restore workflow")
            live = git("rev-parse", "HEAD")
            with patch.dict(os.environ, GIT_DIR=str(tree / ".git"), GIT_WORK_TREE=root):
                gate.verify_product_diff(base, live)
                with self.assertRaisesRegex(gate.GateError, "infrastructure"):
                    gate.verify_product_diff(base, reviewed)


class TestPagination(unittest.TestCase):
    def test_jobs_total_and_multiple_pages(self):
        api = gate.GitHub("xiaqui/appdate", "test-token", "https://api.github.com")
        jobs = [{"id": n} for n in range(103)]
        with patch.object(api, "request", side_effect=[
                {"total_count": 103, "jobs": jobs[:100]}, {"total_count": 103, "jobs": jobs[100:]}]) as read:
            self.assertEqual(api.paginate("/actions/runs/1/attempts/1/jobs", "jobs"), jobs)
        self.assertTrue(read.call_args.args[-1].endswith("page=2"))
        with patch.object(api, "request", return_value={"total_count": 6, "jobs": jobs[:5]}):
            with self.assertRaisesRegex(gate.GateError, "Incomplete"):
                api.paginate("/actions/runs/1/attempts/1/jobs", "jobs")


if __name__ == "__main__":
    unittest.main()
