"""Native Tk interface for LifeOS Bridge."""
from __future__ import annotations

import ipaddress
import os
from pathlib import Path
import socket
import sys
import threading
import tkinter as tk
from tkinter import filedialog, ttk

from bridge import Bridge, BridgeServer, certificate


class Desktop:
    def __init__(self, root: tk.Tk):
        self.root = root
        self.data = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "LifeOSBridge"
        self.server: BridgeServer | None = None
        self.bridge: Bridge | None = None
        self.root.title("LifeOS Bridge")
        self.root.geometry("615x535")
        self.host = tk.StringVar(value=self.guess_address())
        self.port = tk.StringVar(value="6143")
        self.folder = tk.StringVar()
        self.ollama = tk.BooleanVar()
        self.status = tk.StringVar(value="Stopped")
        self.handshake = tk.StringVar()
        frame = ttk.Frame(root, padding=16)
        frame.pack(fill="both", expand=True)
        address = ttk.Frame(frame)
        address.pack(fill="x")
        ttk.Label(address, text="Windows LAN address").pack(side="left")
        ttk.Entry(address, textvariable=self.host, width=17).pack(side="left", padx=8)
        ttk.Entry(address, textvariable=self.port, width=6).pack(side="left")
        ttk.Button(frame, text="Choose receive folder", command=self.choose_folder).pack(anchor="w", pady=5)
        ttk.Label(frame, textvariable=self.folder, wraplength=560).pack(anchor="w")
        ttk.Checkbutton(frame, text="Allow paired Android to use local Ollama", variable=self.ollama,
                        command=self.option).pack(anchor="w", pady=6)
        controls = ttk.Frame(frame)
        controls.pack(fill="x")
        for label, fn in (("Start", self.start), ("Stop", self.stop), ("Pair", self.pair), ("Revoke", self.revoke)):
            ttk.Button(controls, text=label, command=lambda action=fn: self.safely(action)).pack(side="left", padx=2)
        ttk.Entry(frame, textvariable=self.handshake, state="readonly").pack(fill="x", pady=6)
        ttk.Label(frame, textvariable=self.status, wraplength=560).pack(fill="x", pady=4)
        self.text = tk.Text(frame, height=4, wrap="word")
        self.text.pack(fill="x")
        tools = ttk.Frame(frame)
        tools.pack(fill="x", pady=8)
        for label, fn in (("Send clipboard", self.send_clipboard), ("Send typed link", self.send_link),
                          ("Queue files", self.queue_files), ("Copy received text", self.copy_received)):
            ttk.Button(tools, text=label, command=lambda action=fn: self.safely(action)).pack(side="left", padx=2)
        self.received = tk.Listbox(frame, height=5)
        self.received.pack(fill="both", expand=True)
        self.root.protocol("WM_DELETE_WINDOW", self.close)
        self.tick()

    @staticmethod
    def guess_address() -> str:
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
                sock.connect(("192.0.2.1", 80))
                address = sock.getsockname()[0]
            return address if ipaddress.ip_address(address).is_private else "127.0.0.1"
        except OSError:
            return "127.0.0.1"

    def safely(self, action):
        try:
            action()
        except (OSError, ValueError, RuntimeError, tk.TclError) as error:
            self.status.set(str(error))

    def choose_folder(self):
        if self.server:
            self.status.set("Stop Bridge before changing the receive folder.")
            return
        path = filedialog.askdirectory()
        if path:
            self.folder.set(path)

    def start(self):
        if self.server:
            return
        if not self.folder.get():
            raise ValueError("Choose a receive folder first.")
        host = ipaddress.IPv4Address(self.host.get().strip())
        if not (host.is_private or host.is_link_local) or host.is_unspecified:
            raise ValueError("Enter a private Windows IPv4 address.")
        port = int(self.port.get())
        if not 1024 <= port <= 65535:
            raise ValueError("Enter a port from 1024 through 65535.")
        tls, self.fingerprint = certificate(self.data, str(host))
        self.bridge = Bridge(self.data, Path(self.folder.get()))
        self.option()
        self.server = BridgeServer((str(host), port), self.bridge, tls)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.status.set(f"Listening on {host}:{port}. Pair a nearby Android device.")

    def stop(self):
        if self.server:
            self.revoke()
            self.server.shutdown()
            self.server.server_close()
            self.server = self.bridge = None
        self.status.set("Stopped")

    def require(self):
        if not self.bridge:
            raise RuntimeError("Start Bridge first.")
        return self.bridge

    def pair(self):
        bridge = self.require()
        host, port = self.server.server_address
        self.handshake.set(bridge.pairing(f"https://{host}:{port}", self.fingerprint))
        self.root.clipboard_clear()
        self.root.clipboard_append(self.handshake.get())
        self.status.set("Pairing payload copied. Paste it into Android Bridge within 3 minutes.")

    def revoke(self):
        if self.bridge:
            self.bridge.revoke()
        self.handshake.set("")
        self.status.set("Pairing and connected-device access revoked.")

    def option(self):
        if self.bridge:
            self.bridge.ollama = self.ollama.get()

    def send_clipboard(self):
        self.require().enqueue_text("clipboard", self.root.clipboard_get())
        self.status.set("Clipboard text queued for Android.")

    def send_link(self):
        from urllib.parse import urlparse
        value = self.text.get("1.0", "end").strip()
        url = urlparse(value)
        if url.scheme not in {"https", "http"} or not url.hostname or url.username or url.password:
            raise ValueError("Enter an HTTP or HTTPS link.")
        self.require().enqueue_text("link", value)
        self.status.set("Link queued for Android.")

    def queue_files(self):
        bridge = self.require()
        for name in filedialog.askopenfilenames():
            bridge.enqueue_file(Path(name))
        self.status.set("Files queued for Android.")

    def copy_received(self):
        bridge = self.require()
        index = self.received.curselection()
        if not index:
            raise ValueError("Select a received message.")
        with bridge.lock:
            item = bridge.incoming[index[0]]
        if item["kind"] == "file":
            raise ValueError("This file is already in the chosen receive folder.")
        self.root.clipboard_clear()
        self.root.clipboard_append(item["value"])

    def tick(self):
        if self.bridge:
            with self.bridge.lock:
                incoming = self.bridge.incoming[:]
                if self.bridge.token and self.handshake.get():
                    self.handshake.set("")
                    self.status.set(f"Paired with {self.bridge.client}.")
                if not self.bridge.token and self.handshake.get() and time_left(self.bridge.expires) <= 0:
                    self.handshake.set("")
                    self.status.set("Pairing expired.")
            entries = tuple(f'{item["kind"]} · {item["value"].splitlines()[0][:100] if item["value"] else ""}' for item in incoming)
            if entries != self.received.get(0, "end"):
                self.received.delete(0, "end")
                self.received.insert("end", *entries)
        self.root.after(750, self.tick)

    def close(self):
        self.stop()
        self.root.destroy()


def time_left(deadline):
    import time
    return deadline - time.monotonic()


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "--self-test":
        import tempfile
        from pathlib import Path
        marker = Path(sys.argv[2])
        try:
            with tempfile.TemporaryDirectory() as directory:
                tls, pin = certificate(Path(directory), "127.0.0.1")
                assert len(pin) == 64 and tls.minimum_version.name == "TLSv1_2"
            app = tk.Tk()
            app.withdraw()
            app.update_idletasks()
            app.destroy()
            marker.write_text("OK", encoding="utf-8")
        except Exception as error:
            marker.write_text(f"Failed: {error}", encoding="utf-8")
            raise
        sys.exit(0)
    app = tk.Tk()
    Desktop(app)
    app.mainloop()
