import contextlib
import io
import json
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

ROOT = Path(__file__).resolve().parents[2]


class ReleaseGateTests(unittest.TestCase):
    def test_manifest_requires_all_twelve_images_to_have_registry_digests(self):
        tag = "main-" + "a" * 40 + "-123-1"

        def image(command, **kwargs):
            repository = command[-1].split(":")[0]
            return json.dumps([{"RepoDigests": [repository + "@sha256:" + "b" * 64]}])

        output = io.StringIO()
        with patch.dict("os.environ", {"DOCKERHUB_USER": "synthetic", "EATZY_RELEASE_TAG": tag, "GITHUB_SHA": "a" * 40}), patch("subprocess.check_output", side_effect=image), contextlib.redirect_stdout(output):
            runpy.run_path(str(ROOT / "scripts/release-manifest.py"))
        manifest = json.loads(output.getvalue())
        self.assertEqual(len(manifest["images"]), 12)
        self.assertTrue(all(row["tag"].endswith(":" + tag) for row in manifest["images"].values()))

    def test_a_partially_pushed_image_set_cannot_emit_a_deployable_manifest(self):
        output = io.StringIO()
        with patch.dict("os.environ", {"DOCKERHUB_USER": "synthetic", "EATZY_RELEASE_TAG": "main-" + "a" * 40 + "-123-1", "GITHUB_SHA": "a" * 40}), patch("subprocess.check_output", return_value='[{"RepoDigests": []}]'), contextlib.redirect_stdout(output):
            with self.assertRaises(SystemExit):
                runpy.run_path(str(ROOT / "scripts/release-manifest.py"))
        self.assertEqual(output.getvalue(), "")

    def test_mutable_latest_tag_is_rejected(self):
        with patch.dict("os.environ", {"DOCKERHUB_USER": "synthetic", "EATZY_RELEASE_TAG": "latest"}):
            with self.assertRaises(SystemExit):
                runpy.run_path(str(ROOT / "scripts/release-manifest.py"))

    def smoke_response(self, url, **kwargs):
        if url.endswith("/auth/account"):
            raise HTTPError(url, 401, "synthetic unauthenticated", {}, None)
        if url.endswith("/health"):
            data = {"status": "UP"}
        elif url.endswith("/jwks.json"):
            data = {"keys": [{"kty": "RSA"}]}
        else:
            data = {"statusCode": 200, "data": {"result": []}}
        return contextlib.closing(io.BytesIO(json.dumps(data).encode()))

    def test_smoke_checks_business_route_and_unauthenticated_boundary(self):
        with patch("urllib.request.urlopen", side_effect=self.smoke_response), contextlib.redirect_stdout(io.StringIO()):
            runpy.run_path(str(ROOT / "scripts/release-smoke.py"))

    def test_smoke_fails_if_account_route_is_accidentally_public(self):
        def response(url, **kwargs):
            if url.endswith("/auth/account"):
                return contextlib.closing(io.BytesIO(b'{}'))
            return self.smoke_response(url, **kwargs)

        with patch("urllib.request.urlopen", side_effect=response):
            with self.assertRaises(SystemExit):
                runpy.run_path(str(ROOT / "scripts/release-smoke.py"))


if __name__ == "__main__":
    unittest.main()
