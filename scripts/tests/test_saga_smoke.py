"""Safety regression tests for the disposable Saga orchestration and its fault fixture."""
import io
import json
from pathlib import Path
import runpy
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

ROOT = Path(__file__).resolve().parents[2]
MODULE = runpy.run_path(str(ROOT / "scripts/verify-isolated-saga.py"))
Smoke = MODULE["Smoke"]


class SagaSmokeSafetyTests(unittest.TestCase):
    def shell(self):
        smoke = Smoke.__new__(Smoke)
        smoke.project = "eatzy-audit-saga-" + "a" * 12
        smoke.folder = ROOT / "build/review" / smoke.project
        smoke.compose_path = smoke.folder / "compose.json"
        smoke.created = True
        smoke.password = "synthetic-password"
        smoke.db_password = "synthetic-db"
        smoke.store_password = "synthetic-store"
        smoke.credentials = {"ORDER": "synthetic-service-token"}
        smoke.proof = {"passed": True}
        return smoke

    def test_refuses_an_owner_project_before_docker_execution(self):
        smoke = self.shell()
        smoke.project = "eatzy"
        runner = Mock()
        with patch.dict(Smoke.compose.__globals__, {"run": runner}):
            with self.assertRaisesRegex(RuntimeError, "Unsafe Docker project"):
                smoke.compose("down")
        runner.assert_not_called()

    def test_refuses_output_path_outside_ignored_test_directory(self):
        smoke = self.shell()
        smoke.folder = ROOT
        runner = Mock()
        with patch.dict(Smoke.compose.__globals__, {"run": runner}):
            with self.assertRaisesRegex(RuntimeError, "Unsafe output directory"):
                smoke.compose("down")
        runner.assert_not_called()

    def test_compose_always_uses_explicit_empty_environment_and_project(self):
        smoke = self.shell()
        runner = Mock(return_value=SimpleNamespace(returncode=0, stdout=""))
        with patch.dict(Smoke.compose.__globals__, {"run": runner}):
            smoke.compose("up", "-d", "database")
        args = runner.call_args.args
        self.assertIn("--env-file", args)
        self.assertEqual(args[args.index("--env-file") + 1], str(smoke.folder / "empty.env"))
        self.assertEqual(args[args.index("-p") + 1], smoke.project)
        self.assertNotIn("--volumes", args)

    def test_kill_target_requires_both_matching_project_and_purpose_labels(self):
        for labels in ({"com.docker.compose.project": "eatzy", "purpose": "eatzy-isolated-audit"},
                       {"com.docker.compose.project": "eatzy-audit-saga-" + "a" * 12}):
            smoke = self.shell()
            smoke.compose = Mock(return_value=SimpleNamespace(stdout="b" * 64))
            runner = Mock(return_value=SimpleNamespace(stdout=json.dumps([{"Config": {"Labels": labels}}])))
            with patch.dict(Smoke.container.__globals__, {"run": runner}):
                with self.assertRaisesRegex(RuntimeError, "ownership"):
                    smoke.container("order")
            self.assertEqual(runner.call_args.args[:2], ("docker", "inspect"))

    def test_cleanup_runs_even_if_log_capture_times_out(self):
        smoke = self.shell()
        smoke.compose = Mock(side_effect=[TimeoutError(), SimpleNamespace(returncode=0)])
        runner = Mock(return_value=SimpleNamespace(stdout=""))
        with patch.dict(Smoke.cleanup.__globals__, {"run": runner}):
            smoke.cleanup()
        self.assertEqual(smoke.compose.call_args_list[-1].args[0], "down")
        self.assertTrue(smoke.proof["cleanedUp"])
        self.assertEqual(smoke.proof["logCaptureFailure"], "TimeoutError")

    def test_remaining_project_resources_fail_the_cleanup_proof(self):
        smoke = self.shell()
        smoke.compose = Mock(side_effect=[TimeoutError(), SimpleNamespace(returncode=1)])
        runner = Mock(return_value=SimpleNamespace(stdout="still-owned-resource"))
        with patch.dict(Smoke.cleanup.__globals__, {"run": runner}):
            smoke.cleanup()
        self.assertFalse(smoke.proof["cleanedUp"])
        self.assertFalse(smoke.proof["passed"])
        for call in runner.call_args_list:
            self.assertIn("label=com.docker.compose.project=" + smoke.project, call.args)

    def test_redaction_removes_generated_credentials_and_jwts(self):
        smoke = self.shell()
        value = smoke.redact("synthetic-password synthetic-db synthetic-store synthetic-service-token eyJheader.payload.signature")
        self.assertNotIn("synthetic-", value)
        self.assertNotIn("eyJ", value)

    def test_external_payment_provider_is_rejected_before_any_http_call(self):
        smoke = self.shell()
        smoke.api = Mock()
        for method in ("VNPAY", "MOMO", "BANK", "https://provider.example.test"):
            with self.subTest(method=method), self.assertRaisesRegex(RuntimeError, "providers are excluded"):
                smoke.create(1, "synthetic-token", "synthetic-key", method)
        smoke.api.assert_not_called()

    def test_external_fault_fixture_never_serves_local_files(self):
        fixture = runpy.run_path(str(ROOT / "scripts/saga-fixture-server.py"))
        handler = fixture["Handler"].__new__(fixture["Handler"])
        handler.path = "/../../audit.jks"
        handler.reply = Mock()
        handler.do_GET()
        self.assertEqual(handler.reply.call_args.args[0], 503)
        self.assertEqual(fixture["STATE"]["providerCalls"], 1)


if __name__ == "__main__":
    unittest.main()
