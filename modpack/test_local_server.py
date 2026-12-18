"""Run with python -m unittest discover -s modpack."""

from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import manage


class LocalServerTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def install(self, instance, side="server"):
        args = ["manage.py", "install", "--profile", "base", "--side", side, "--instance", str(instance)]
        with patch("sys.argv", args), patch.object(manage, "LOCAL_RUN", self.root.resolve() / "run"):
            manage.main()

    def test_install_and_redeploy_in_local_directory(self):
        instance = self.root / "run" / "test-server"
        path = instance / "server.properties"
        self.install(instance)
        self.assertEqual(set(path.read_bytes().splitlines()), {
            b"online-mode=false", b"enforce-secure-profile=false", b"server-ip=127.0.0.1"})
        path.write_bytes(b"# online-mode=true\r\nlevel-name=review\r\nonline-mode = true\r\n")
        self.install(instance)
        expected = (b"# online-mode=true\r\nlevel-name=review\r\nonline-mode=false\r\n"
                    b"enforce-secure-profile=false\r\n")
        self.assertEqual(path.read_bytes(), expected)
        self.install(instance)
        self.assertEqual(path.read_bytes(), expected)

    def test_client_and_external_server_untouched(self):
        client = self.root / "run" / "client"
        self.install(client, "client")
        self.assertFalse((client / "server.properties").exists())
        path = self.root / "server.properties"
        path.write_bytes(b"online-mode=true\n")
        self.install(self.root)
        self.assertEqual(path.read_bytes(), b"online-mode=true\n")
