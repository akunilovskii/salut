"""Guard the phone UI against reintroducing a web page for channel content."""
from pathlib import Path
import re
import unittest


class NativeChannelTest(unittest.TestCase):
    def test_native_phone_ui(self):
        phone = Path(__file__).resolve().parents[2] / "smarttubetv/src/stmobile"
        self.assertTrue((phone / "AndroidManifest.xml").is_file())
        forbidden = re.compile(
            r"\bandroid\.webkit\.WebView\b|<WebView\b|\bnew\s+WebView\s*\("
        )
        for path in phone.rglob("*"):
            if path.suffix in {".java", ".kt", ".xml"}:
                self.assertNotRegex(path.read_text(encoding="utf-8"), forbidden, str(path))
