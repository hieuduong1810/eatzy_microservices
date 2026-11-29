"""Prevent local initialization from replacing the password of an existing signing key."""
import shutil
import subprocess
import unittest
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
POWERSHELL = shutil.which('powershell') or shutil.which('pwsh')


@unittest.skipUnless(POWERSHELL, 'PowerShell is required for the local setup helper')
class LocalSigningIdentityTests(unittest.TestCase):
    def setUp(self):
        self.scratch = (ROOT / 'build/review/init-local-tests').resolve()
        self.folder = self.scratch / uuid.uuid4().hex
        self.folder.mkdir(parents=True)

    def tearDown(self):
        if self.folder.resolve().parent != self.scratch:
            raise RuntimeError('Refusing cleanup outside the synthetic fixture directory')
        shutil.rmtree(self.folder)

    def initialize(self, content):
        path = self.folder / 'fixture.env'
        path.write_text(content, encoding='utf-8')
        before = path.read_bytes()
        result = subprocess.run([POWERSHELL, '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File',
                                 str(ROOT / 'scripts/init-local.ps1'), '-EnvFile', str(path.relative_to(ROOT))],
                                cwd=ROOT, capture_output=True, timeout=20)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(path.read_bytes(), before, 'Rejected setup must not add random credentials')
        self.assertFalse((self.folder / 'local/monitoring').exists())
        return result.stdout + result.stderr

    def test_existing_key_without_password_fails_before_any_env_mutation(self):
        key = self.folder / 'existing.jks'
        # The guard must not even open/replace the existing key without its password.
        key.write_bytes(b'synthetic existing signing identity')
        output = self.initialize('JWT_KEYSTORE_FILE=' + key.relative_to(ROOT).as_posix() + '\n')
        self.assertIn(b'Refusing to generate a new password', output)
        self.assertEqual(key.read_bytes(), b'synthetic existing signing identity')

    def test_key_path_outside_repository_fails_before_any_env_mutation(self):
        output = self.initialize('JWT_KEYSTORE_FILE=../outside-signing-key.jks\n')
        self.assertIn(b'keystore must be inside this repository', output)

    def test_custom_environment_uses_separate_monitoring_credentials(self):
        key = self.folder / 'existing.jks'
        key.write_bytes(b'synthetic existing key; generation is not needed')
        env = self.folder / 'fixture.env'
        env.write_text('JWT_KEYSTORE_FILE=' + key.relative_to(ROOT).as_posix()
                       + '\nJWT_KEYSTORE_PASSWORD=synthetic-password\nEATZY_METRICS_TOKEN=' + 'x' * 32 + '\n', encoding='utf-8')
        original = ROOT / 'local/monitoring/metrics-token'
        original_bytes = original.read_bytes() if original.exists() else None
        result = subprocess.run([POWERSHELL, '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File',
                                 str(ROOT / 'scripts/init-local.ps1'), '-EnvFile', str(env.relative_to(ROOT))],
                                cwd=ROOT, capture_output=True, timeout=20)
        self.assertEqual(result.returncode, 0, 'Separate environment initialization must succeed')
        self.assertEqual((self.folder / 'local/fixture.env.monitoring/metrics-token').read_text(), 'x' * 32)
        self.assertEqual(original.read_bytes() if original.exists() else None, original_bytes)
