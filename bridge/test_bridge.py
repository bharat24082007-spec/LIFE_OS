import base64
from contextlib import contextmanager
import http.client
import io
import json
from pathlib import Path
import ssl
import tempfile
from threading import Thread
import unittest
from unittest.mock import patch

from bridge import Bridge, BridgeServer, certificate, digest, safe_name


@contextmanager
def running():
    with tempfile.TemporaryDirectory() as directory:
        home = Path(directory)
        bridge = Bridge(home, home / "inbox")
        tls, fingerprint = certificate(home, "127.0.0.1")
        server = BridgeServer(("127.0.0.1", 0), bridge, tls)
        thread = Thread(target=server.serve_forever, daemon=True)
        thread.start()
        port = server.server_address[1]
        trust = ssl.create_default_context(cafile=str(home / "cert.pem"))
        try:
            yield bridge, home, port, trust, fingerprint
        finally:
            server.shutdown()
            server.server_close()
            thread.join()


def request(port, trust, method, path, data=None, token="", extra=None):
    headers = dict(extra or {})
    if token:
        headers["Authorization"] = "Bearer " + token
    if isinstance(data, dict):
        data = json.dumps(data).encode()
        headers["Content-Type"] = "application/json"
    conn = http.client.HTTPSConnection("127.0.0.1", port, context=trust, timeout=4)
    try:
        conn.request(method, path, data, headers)
        reply = conn.getresponse()
        return reply.status, reply.read()
    finally:
        conn.close()


class BridgeTest(unittest.TestCase):
    def test_pairing_is_single_use_and_revocable(self):
        with running() as (bridge, _, port, trust, fingerprint):
            self.assertEqual(request(port, trust, "GET", "/status")[0], 401)
            payload = json.loads(bridge.pairing(f"https://127.0.0.1:{port}", fingerprint))
            self.assertEqual(payload["sha256"], fingerprint)
            self.assertEqual(request(port, trust, "POST", "/pair", {"name": "Fixture", "code": "wrong"})[0], 401)
            args = {"name": "Fixture", "code": payload["code"]}
            code, raw = request(port, trust, "POST", "/pair", args)
            self.assertEqual(code, 200)
            token = json.loads(raw)["token"]
            self.assertEqual(request(port, trust, "POST", "/pair", args)[0], 401)
            self.assertEqual(request(port, trust, "GET", "/status", token=token)[0], 200)
            bridge.revoke()
            self.assertEqual(request(port, trust, "GET", "/status", token=token)[0], 401)

    def test_rejects_wrong_certificate(self):
        with running() as (_, _, port, _, _):
            with running() as (_, _, _, other, _):
                with self.assertRaises(ssl.SSLCertVerificationError):
                    request(port, other, "GET", "/status")

    def test_files_in_both_directions_keep_hashes_and_reject_bad_names(self):
        with running() as (bridge, home, port, trust, _):
            token = self.token(bridge)
            blob = b"synthetic bytes"
            headers = {"X-Name": base64.b64encode(b"report.txt").decode(), "X-Sha256": digest(blob)}
            self.assertEqual(request(port, trust, "POST", "/file", blob, token, headers)[0], 200)
            self.assertEqual(request(port, trust, "POST", "/file", blob, token, headers)[0], 200)
            self.assertEqual((bridge.inbox / "report.txt").read_bytes(), blob)
            self.assertEqual((bridge.inbox / "report (1).txt").read_bytes(), blob)
            self.assertEqual(request(port, trust, "POST", "/file", b"corrupted", token, headers)[0], 400)
            headers["X-Name"] = base64.b64encode(b"../escape").decode()
            self.assertEqual(request(port, trust, "POST", "/file", blob, token, headers)[0], 400)
            self.assertFalse((home / "escape").exists())
            for name in ("c:\\bad", "NUL.txt", "x."):
                with self.assertRaises(ValueError):
                    safe_name(name)
            bridge.enqueue_file(bridge.inbox / "report.txt")
            item = json.loads(request(port, trust, "GET", "/items", token=token)[1])[0]
            self.assertEqual(request(port, trust, "GET", "/files/" + item["id"], token=token), (200, blob))
            self.assertEqual(request(port, trust, "POST", "/ack/" + item["id"], {}, token)[0], 200)
            self.assertEqual(request(port, trust, "GET", "/files/" + item["id"], token=token)[0], 404)

    def test_interrupted_upload_and_ollama_paths(self):
        with running() as (bridge, _, port, trust, _):
            token = self.token(bridge)
            conn = http.client.HTTPSConnection("127.0.0.1", port, context=trust, timeout=4)
            conn.connect()
            conn.putrequest("POST", "/file")
            conn.putheader("Content-Length", "100")
            conn.putheader("Authorization", "Bearer " + token)
            conn.putheader("X-Name", "cmVwb3J0LnR4dA==")
            conn.endheaders()
            conn.send(b"partial")
            conn.close()
            self.assertEqual(list(bridge.inbox.iterdir()), [])
            self.assertEqual(request(port, trust, "GET", "/api/tags", token=token)[0], 404)
            bridge.ollama = True
            with patch("urllib.request.OpenerDirector.open", side_effect=OSError):
                self.assertEqual(request(port, trust, "GET", "/api/tags", token=token)[0], 503)

    def test_ollama_stream_stays_inside_authenticated_proxy(self):
        with running() as (bridge, _, port, trust, _):
            bridge.ollama = True
            token = self.token(bridge)
            frame = b'{"message":{"content":"fixture"},"done":true}\n'
            with patch("urllib.request.OpenerDirector.open", return_value=io.BytesIO(frame)) as local:
                self.assertEqual(request(port, trust, "POST", "/api/chat", {"model": "fixture"})[0], 401)
                self.assertFalse(local.called)
                status, body = request(port, trust, "POST", "/api/chat", {"model": "fixture"}, token)
                self.assertEqual((status, body), (200, frame))
                self.assertEqual(local.call_args.args[0].full_url, "http://127.0.0.1:11434/api/chat")

    @staticmethod
    def token(bridge):
        payload = json.loads(bridge.pairing("https://127.0.0.1:6143", "fixture"))
        return bridge.pair(payload["code"], "Fixture")


if __name__ == "__main__":
    unittest.main()
