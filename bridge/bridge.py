"""LifeOS Bridge desktop service and native Windows controls."""
from __future__ import annotations

import base64
import ctypes
import hashlib
import hmac
import http.server
import ipaddress
import json
import os
from pathlib import Path
import re
import secrets
import socket
import ssl
import threading
import time
import urllib.error
import urllib.request
import uuid

MAX_FILE = 25 * 1024 * 1024
MAX_TEXT = 16_384
MAX_ITEMS = 32
SAFE_NAME = re.compile(r"[^<>:\"/\\|?*\x00-\x1f]{1,120}")
RESERVED = re.compile(r"^(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\.|$)", re.I)


def safe_name(name: str) -> str:
    if not SAFE_NAME.fullmatch(name) or name.endswith((".", " ")) or RESERVED.match(name):
        raise ValueError("Invalid file name")
    return name


def digest(value: bytes) -> str:
    return hashlib.sha256(value).hexdigest()


class Bridge:
    def __init__(self, home: Path, inbox: Path):
        self.home = home
        self.inbox = inbox
        self.inbox.mkdir(parents=True, exist_ok=True)
        self.home.mkdir(parents=True, exist_ok=True)
        self.outbox = home / "outbox"
        self.outbox.mkdir(exist_ok=True)
        self.lock = threading.RLock()
        self.code = ""
        self.expires = 0.0
        self.token = ""
        self.client = ""
        self.connected_at = 0
        self.ollama = False
        self.incoming: list[dict] = []
        self.outgoing: list[dict] = []

    def pairing(self, url: str, fingerprint: str) -> str:
        with self.lock:
            self.code = secrets.token_urlsafe(24)
            self.expires = time.monotonic() + 180
            return json.dumps({"url": url, "sha256": fingerprint, "code": self.code}, separators=(",", ":"))

    def pair(self, code: str, label: str) -> str:
        with self.lock:
            if not self.code or time.monotonic() > self.expires or not hmac.compare_digest(code, self.code):
                raise PermissionError
            self.code = ""
            self.token = secrets.token_urlsafe(32)
            self.client = label[:80]
            self.connected_at = int(time.time())
            return self.token

    def verify(self, authorization: str) -> bool:
        with self.lock:
            return bool(self.token) and hmac.compare_digest(authorization, "Bearer " + self.token)

    def revoke(self) -> None:
        with self.lock:
            self.token = self.code = self.client = ""
            for item in self.outgoing:
                if item["kind"] == "file":
                    (self.outbox / item["id"]).unlink(missing_ok=True)
            self.incoming.clear()
            self.outgoing.clear()

    def accept_file(self, name: str, value: bytes, checksum: str) -> str:
        safe_name(name)
        if not hmac.compare_digest(digest(value), checksum):
            raise ValueError("Integrity check failed")
        target = self.inbox / name
        for attempt in range(1000):
            if attempt:
                original = Path(name)
                target = self.inbox / f"{original.stem} ({attempt}){original.suffix}"
            try:
                with target.open("xb") as output:
                    try:
                        output.write(value)
                    except OSError:
                        output.close()
                        target.unlink(missing_ok=True)
                        raise
                break
            except FileExistsError:
                continue
        else:
            raise OSError("Too many files with this name")
        self.record({"kind": "file", "value": target.name})
        return target.name

    def record(self, item: dict) -> None:
        with self.lock:
            self.incoming = (self.incoming + [item])[-MAX_ITEMS:]

    def enqueue_text(self, kind: str, value: str) -> None:
        if kind not in {"clipboard", "link"} or len(value.encode()) > MAX_TEXT or not value.strip():
            raise ValueError("Invalid message")
        with self.lock:
            if len(self.outgoing) >= MAX_ITEMS or sum(len(item["value"].encode()) for item in self.outgoing) + len(value.encode()) > 120_000:
                raise ValueError("Outbox is full")
            self.outgoing.append({"id": uuid.uuid4().hex, "kind": kind, "value": value})

    def enqueue_file(self, source: Path) -> None:
        name = safe_name(source.name)
        with source.open("rb") as input_stream:
            data = input_stream.read(MAX_FILE + 1)
        if len(data) > MAX_FILE:
            raise ValueError("File exceeds 25 MiB")
        identifier = uuid.uuid4().hex
        with self.lock:
            if len(self.outgoing) >= MAX_ITEMS:
                raise ValueError("Outbox is full")
            (self.outbox / identifier).write_bytes(data)
            self.outgoing.append({"id": identifier, "kind": "file", "value": name, "sha256": digest(data), "size": len(data)})

    def get_file(self, identifier: str) -> bytes:
        with self.lock:
            if not any(item["id"] == identifier and item["kind"] == "file" for item in self.outgoing):
                raise FileNotFoundError
            return (self.outbox / identifier).read_bytes()

    def acknowledge(self, identifier: str) -> None:
        with self.lock:
            for item in self.outgoing:
                if item["id"] == identifier:
                    if item["kind"] == "file":
                        (self.outbox / identifier).unlink(missing_ok=True)
                    self.outgoing.remove(item)
                    return


class PowerStatus(ctypes.Structure):
    _fields_ = [("line", ctypes.c_ubyte), ("flag", ctypes.c_ubyte), ("percent", ctypes.c_ubyte),
                ("reserved", ctypes.c_ubyte), ("lifetime", ctypes.c_uint32), ("full", ctypes.c_uint32)]


def device_info(bridge: Bridge) -> dict:
    import shutil
    power = PowerStatus()
    has_power = os.name == "nt" and ctypes.windll.kernel32.GetSystemPowerStatus(ctypes.byref(power))
    return {"name": socket.gethostname(), "available": shutil.disk_usage(bridge.inbox).free,
            "battery": power.percent if has_power and power.percent <= 100 else None,
            "charging": power.line == 1 if has_power and power.line != 255 else None,
            "connectedAt": bridge.connected_at, "ollama": bridge.ollama}


class Handler(http.server.BaseHTTPRequestHandler):
    server: BridgeServer

    def setup(self) -> None:
        self.request.settimeout(15)
        super().setup()

    def log_message(self, *_args) -> None:
        pass

    def do_GET(self) -> None:
        self.dispatch("GET")

    def do_POST(self) -> None:
        self.dispatch("POST")

    def reply(self, value: dict | list, status: int = 200) -> None:
        data = json.dumps(value, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def body(self, limit: int) -> bytes:
        length = int(self.headers.get("Content-Length", "-1"))
        if self.headers.get("Transfer-Encoding") or not 0 <= length <= limit:
            raise ValueError("Invalid request size")
        data = self.rfile.read(length)
        if len(data) != length:
            raise ConnectionError
        return data

    def dispatch(self, method: str) -> None:
        bridge = self.server.bridge
        try:
            if (method, self.path) == ("POST", "/pair"):
                value = json.loads(self.body(4096))
                self.reply({"token": bridge.pair(value["code"], value["name"])})
                return
            if not bridge.verify(self.headers.get("Authorization", "")):
                raise PermissionError
            if (method, self.path) == ("GET", "/status"):
                self.reply(device_info(bridge))
            elif (method, self.path) == ("GET", "/items"):
                with bridge.lock:
                    self.reply(list(bridge.outgoing))
            elif (method, self.path) == ("POST", "/text"):
                item = json.loads(self.body(MAX_TEXT * 2))
                if item["kind"] not in {"clipboard", "link"} or len(item["value"].encode()) > MAX_TEXT:
                    raise ValueError("Invalid message")
                if not bridge.verify(self.headers.get("Authorization", "")):
                    raise PermissionError
                bridge.record({"kind": item["kind"], "value": item["value"]})
                self.reply({"saved": True})
            elif (method, self.path) == ("POST", "/file"):
                name = base64.b64decode(self.headers.get("X-Name", ""), validate=True).decode()
                data = self.body(MAX_FILE)
                if not bridge.verify(self.headers.get("Authorization", "")):
                    raise PermissionError
                saved = bridge.accept_file(name, data, self.headers.get("X-Sha256", ""))
                self.reply({"saved": saved})
            elif method == "GET" and re.fullmatch(r"/files/[a-f0-9]{32}", self.path):
                data = bridge.get_file(self.path.rsplit("/", 1)[1])
                self.send_response(200)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            elif method == "POST" and re.fullmatch(r"/ack/[a-f0-9]{32}", self.path):
                bridge.acknowledge(self.path.rsplit("/", 1)[1])
                self.reply({"saved": True})
            elif bridge.ollama and (method, self.path) in {("GET", "/api/tags"), ("POST", "/api/chat")}:
                self.proxy_ollama(method)
            else:
                self.reply({"error": "Unknown request"}, 404)
        except PermissionError:
            self.reply({"error": "Unauthorized"}, 401)
        except FileNotFoundError:
            self.reply({"error": "File unavailable"}, 404)
        except (ValueError, TypeError, KeyError, AttributeError):
            self.reply({"error": "Invalid request"}, 400)
        except (ConnectionError, TimeoutError):
            self.close_connection = True
        except OSError:
            self.reply({"error": "Operation unavailable"}, 503)

    def proxy_ollama(self, method: str) -> None:
        body = self.body(32_768) if method == "POST" else None
        request = urllib.request.Request("http://127.0.0.1:11434" + self.path, data=body, method=method,
                                         headers={"Content-Type": "application/json"})
        try:
            opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), RejectRedirect())
            response = opener.open(request, timeout=60)
        except (OSError, urllib.error.URLError):
            self.reply({"error": "Local Ollama unavailable"}, 503)
            return
        with response:
            self.send_response(200)
            self.send_header("Content-Type", "application/x-ndjson" if method == "POST" else "application/json")
            self.end_headers()
            remaining = 1_048_576
            while remaining > 0:
                if not self.server.bridge.verify(self.headers.get("Authorization", "")):
                    break
                chunk = response.readline(min(remaining, 65_536))
                if not chunk:
                    break
                self.wfile.write(chunk)
                self.wfile.flush()
                remaining -= len(chunk)


class RejectRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *_args, **_kwargs):
        return None


class BridgeServer(http.server.ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, address, bridge: Bridge, tls: ssl.SSLContext):
        self.bridge = bridge
        self.tls = tls
        self.slots = threading.BoundedSemaphore(6)
        super().__init__(address, Handler)

    def process_request(self, request, address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        super().process_request(request, address)

    def process_request_thread(self, request, address):
        try:
            request.settimeout(8)
            secure = self.tls.wrap_socket(request, server_side=True)
            super().process_request_thread(secure, address)
        except OSError:
            self.shutdown_request(request)
        finally:
            self.slots.release()


def certificate(home: Path, host: str) -> tuple[ssl.SSLContext, str]:
    from datetime import datetime, timedelta, timezone
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID

    home.mkdir(parents=True, exist_ok=True)
    cert_path, key_path = home / "cert.pem", home / "key.pem"
    ip = ipaddress.IPv4Address(host)
    existing = None
    if cert_path.exists() and key_path.exists():
        existing = x509.load_pem_x509_certificate(cert_path.read_bytes())
        addresses = existing.extensions.get_extension_for_class(x509.SubjectAlternativeName).value.get_values_for_type(x509.IPAddress)
        if ip not in addresses or existing.not_valid_after_utc <= datetime.now(timezone.utc):
            existing = None
    if existing is None:
        key = ec.generate_private_key(ec.SECP256R1())
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "LifeOS Bridge")])
        now = datetime.now(timezone.utc)
        existing = (x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key())
                    .serial_number(x509.random_serial_number()).not_valid_before(now - timedelta(minutes=5))
                    .not_valid_after(now + timedelta(days=365))
                    .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ip)]), critical=False)
                    .sign(key, hashes.SHA256()))
        with key_path.open("wb") as key_file:
            key_file.write(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
        cert_path.write_bytes(existing.public_bytes(serialization.Encoding.PEM))
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.minimum_version = ssl.TLSVersion.TLSv1_2
    tls.load_cert_chain(cert_path, key_path)
    return tls, digest(existing.public_bytes(serialization.Encoding.DER))
