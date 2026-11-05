import contextlib
import io
import json
from pathlib import Path
import runpy
import shutil
import uuid
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / "audit-java-dependencies.py"


@contextlib.contextmanager
def workspace_temporary_directory(scratch):
    # Python's Windows mode-0700 tempfile ACL drops inherited sandbox capabilities.
    # These synthetic public-coordinate fixtures can inherit the workspace ACL instead.
    folder = scratch / uuid.uuid4().hex
    folder.mkdir()
    try:
        yield folder
    finally:
        if folder.resolve().parent != scratch.resolve():
            raise RuntimeError("Refusing cleanup outside the owned test scratch directory")
        shutil.rmtree(folder)


class JavaAuditTests(unittest.TestCase):
    def run_audit(self, response=None, failure=None):
        scratch = SCRIPT.parent.parent / "build/review/audit-script-tests"
        scratch.mkdir(parents=True, exist_ok=True)
        with workspace_temporary_directory(scratch) as folder:
            root = Path(folder)
            inventory = root / "inventory.tsv"
            inventory.write_text("service-a\tpublic.group\tpublic-artifact\t1.0\t" + "a" * 64 + "\n"
                                 "service-b\tpublic.group\tpublic-artifact\t1.0\t" + "a" * 64 + "\n", encoding="utf-8")
            with patch("sys.argv", [str(SCRIPT), "--inventory", str(inventory), "--output", str(root)]), \
                 patch("urllib.request.urlopen", side_effect=failure, return_value=contextlib.closing(io.BytesIO(json.dumps(response).encode()))), \
                 contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as exit_result:
                    runpy.run_path(str(SCRIPT), run_name="__main__")
            return exit_result.exception.code, json.loads((root / "java-dependency-audit.json").read_text()), json.loads((root / "java-runtime-sbom.cdx.json").read_text())

    def test_vulnerability_blocks_and_duplicate_coordinates_retain_both_modules(self):
        code, report, bom = self.run_audit({"results": [{"vulns": [{"id": "GHSA-synthetic"}]}]})
        self.assertEqual(code, 1)
        self.assertTrue(report["completed"])
        self.assertEqual(report["coordinateCount"], 1)
        self.assertEqual(report["findings"][0]["modules"], ["service-a", "service-b"])
        self.assertEqual(len(bom["components"]), 1)
        self.assertEqual(bom["components"][0]["hashes"][0]["content"], "a" * 64)

    def test_incomplete_osv_response_cannot_report_a_clean_audit(self):
        code, report, _ = self.run_audit({"results": []})
        self.assertEqual(code, 2)
        self.assertFalse(report["completed"])

    def test_network_failure_cannot_report_a_clean_audit(self):
        code, report, _ = self.run_audit(failure=TimeoutError("synthetic"))
        self.assertEqual(code, 2)
        self.assertFalse(report["completed"])

    def test_clean_complete_response_passes(self):
        code, report, _ = self.run_audit({"results": [{}]})
        self.assertEqual(code, 0)
        self.assertEqual(report["findings"], [])


if __name__ == "__main__":
    unittest.main()
