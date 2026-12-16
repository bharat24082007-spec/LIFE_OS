"""Exercise Android and Windows together using an emulator-only loopback fixture."""
import base64
import json
from pathlib import Path
import subprocess
import sys

from test_bridge import running


def main(device):
    with running() as (bridge, home, port, _, pin):
        source = home / "windows-fixture.txt"
        source.write_text("Windows synthetic file", encoding="utf-8")
        bridge.enqueue_file(source)
        bridge.enqueue_text("clipboard", "Windows synthetic clipboard")
        payload = bridge.pairing(f"https://127.0.0.1:{port}", pin)
        fixture = base64.urlsafe_b64encode(payload.encode()).decode()
        adb = ["adb", "-s", device]
        transport = f"tcp:{port}"
        subprocess.run(adb + ["reverse", transport, transport], check=True)
        try:
            results = subprocess.run(adb + [
                "shell", "am", "instrument", "-w", "-e", "class",
                "app.lifeos.BridgeIntegrationTest", "-e", "bridgeFixture", fixture,
                "app.lifeos.test/androidx.test.runner.AndroidJUnitRunner",
            ], check=True, capture_output=True, text=True)
            print(results.stdout.strip())
            assert "OK (1 test)" in results.stdout, "Instrumentation failed"
            assert any(item["value"] == "Android synthetic clipboard" for item in bridge.incoming)
            assert any(path.read_bytes() == b"Android synthetic file" for path in bridge.inbox.iterdir())
            assert not any(item["kind"] == "file" for item in bridge.outgoing)
        finally:
            subprocess.run(adb + ["reverse", "--remove", transport], check=True)


if __name__ == "__main__":
    main(sys.argv[1])
