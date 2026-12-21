#!/usr/bin/env python3
"""Stands in for Hermes on an emulator, so the app can be walked through without a model or a key.

    fake_hermes.py CALLS.log          beside the emulator, both ports
    fake_hermes.py --phone PORT       on the phone itself (hermes-on-phone.sh starts it)

Answers the slice of Hermes's API server (8652) and of `hermes serve` (8653) that Lemux uses, with
made-up chats. Beside an emulator, `adb reverse` puts both ports on it and every call is logged as one
line. On a phone nothing is logged, because a person may type a real key, and picking a model is
written to config.yaml as Hermes would.
"""
import json
import os
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import unquote, urlparse

PHONE = sys.argv[1] == "--phone"
LOG = open(os.devnull if PHONE else sys.argv[1], "a", buffering=1)
NOW = time.time()
LOCK = threading.Lock()


def msg(role, content, ago, **more):
    return dict(role=role, content=content, timestamp=NOW - ago, **more)


def chat(id, title, ago, *messages, **more):
    return dict(id=id, title=title, last_active=NOW - ago, messages=list(messages), **more)


CHATS = {
    "default": [
        chat("lemux-main", "Main chat", 240,
             msg("user", "Is the backup script still running?", 300),
             msg("assistant", "", 296, reasoning="They mean the nightly backup. I can look for its process before answering.",
                 tool_calls=[{"function": {"name": "terminal", "arguments": '{"command": "pgrep -fa backup.sh"}'}}]),
             msg("tool", "8121 bash backup.sh", 295),
             msg("assistant", "Yes. It has been running for **3 hours** and has copied 41 of 52 folders.\n\n- Photos: done\n- Music: done\n- Documents: in progress", 240,
                 reasoning="It is process 8121. The log says 41 of 52 folders.")),
        chat("d1", "Fix the greenhouse sensor", 3600, msg("user", "The sensor reads zero", 3600), msg("assistant", "Check pin 4.", 3590), pinned=True),
        chat("d2", "Accordion practice plan", 9000, msg("user", "Plan it", 9000)),
        chat("d3", "Compare two solar panels", 90000),
        chat("d4", "Rename 400 photos", 200000),
        chat("d5", "Bread, but in Celsius", 400000),
        chat("d6", "Old router settings", 900000),
    ],
    "bob": [chat("b1", "Weekly parts order", 1200, msg("user", "Order the parts", 1200)), chat("b2", "Shift swap note", 50000)],
}
MODELS = {"providers": [{
    "slug": "openai-codex", "name": "ChatGPT", "authenticated": True, "is_current": True,
    "models": ["gpt-6.2-sol", {"id": "gpt-6.1-terra"}],
    "capabilities": {"gpt-6.2-sol": {"reasoning": True}, "gpt-6.1-terra": {"reasoning": True}}}]}


def find(profile, id):
    return next((c for c in CHATS.setdefault(profile, []) if c["id"] == id), None)


def remember(data):
    home = os.environ["HERMES_HOME"]
    if data.get("profile"):
        home = os.path.join(home, "profiles", os.path.basename(data["profile"]))
    path = os.path.join(home, "config.yaml")
    old = open(path).read() if os.path.exists(path) else ""
    rest = re.sub(r"(?m)^model:.*\n(?:[ \t]+.*\n?)*", "", old)
    with open(path, "w") as f:
        f.write("model:\n  default: %s\n  provider: %s\n" % (json.dumps(data.get("model")), json.dumps(data.get("provider"))) + rest)


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def body(self):
        if self.headers.get("Transfer-Encoding", "").lower() == "chunked":
            out = b""
            while True:
                n = int(self.rfile.readline().split(b";")[0], 16)
                out += self.rfile.read(n)
                self.rfile.readline()
                if n == 0:
                    return out
        return self.rfile.read(int(self.headers.get("Content-Length") or 0))

    def answer(self, o, status=200):
        b = json.dumps(o).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def handle_any(self):
        raw = self.body()
        port = self.server.server_address[1]
        LOG.write("%d %s %s %s\n" % (port, self.command, self.path, raw.decode("utf-8", "replace")[:600]))
        data = json.loads(raw) if raw[:1] == b"{" else {}
        path = urlparse(self.path).path
        if port == 8653:
            return self.answer(self.serve_api(path, data))
        profile = "default"
        if path.startswith("/p/"):
            _, _, profile, rest = path.split("/", 3)
            profile, path = unquote(profile), "/" + rest
        self.api(profile, path, data)

    do_GET = do_POST = do_PUT = do_PATCH = do_DELETE = handle_any

    def serve_api(self, path, data):
        if path.endswith("/start"):
            return {"session_id": "s1", "flow": "device_code", "user_code": "ABCD-1234",
                    "verification_url": "https://auth.example/device", "expires_in": 900, "poll_interval": 1}
        if "/poll/" in path:
            time.sleep(6)
            return {"session_id": "s1", "status": "approved", "account_email": "someone@example.com"}
        if path == "/api/model/set" and PHONE:
            remember(data)
        if path == "/api/model/recommended-default":
            return {"model": "gpt-6.1-terra"}
        if path == "/api/model/options":
            return MODELS
        if path == "/api/skills":
            return [{"name": "weather", "description": "Checks the weather", "category": "general", "enabled": True}]
        if path == "/api/messaging/platforms":
            return {"platforms": []}
        return {"ok": True, "version": "0.23.6"}

    def api(self, profile, path, data):
        if path == "/health":
            return self.answer({"status": "ok"})
        if path == "/api/model/options":
            return self.answer(MODELS)
        if path == "/api/sessions":
            if self.command == "POST":
                c = chat(data.get("id") or "x%d" % time.time(), data.get("title"), 0)
                c["last_active"] = time.time()
                CHATS.setdefault(profile, []).insert(0, c)
                return self.answer({"session": c})
            return self.answer({"data": [{k: v for k, v in c.items() if k != "messages"} for c in CHATS.get(profile, [])]})
        if path.startswith("/api/sessions/"):
            parts = path.split("/")
            c = find(profile, unquote(parts[3]))
            if c is None:
                return self.answer({"error": {"message": "no such session"}}, 404)
            what = "/".join(parts[4:])
            if what == "messages":
                return self.answer({"data": c["messages"]})
            if what == "chat/stream":
                return self.stream(c, data)
            if self.command == "PATCH":
                c.update(data)
            if self.command == "DELETE":
                CHATS[profile].remove(c)
            return self.answer({"session": {k: v for k, v in c.items() if k != "messages"}})
        self.answer({})

    def stream(self, c, data):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.end_headers()
        said = data.get("message")
        said = said if isinstance(said, str) else said[0]["text"]

        def send(event, **d):
            d["run_id"] = "r1"
            self.wfile.write(("event: %s\ndata: %s\n\n" % (event, json.dumps(d))).encode())
            self.wfile.flush()

        start = time.time()
        c["messages"].append(dict(role="user", content=said, timestamp=start))
        thought = ("They want to know what is on this phone. The home folder is the place to look first, "
                   "then the folder's biggest files, so the answer can name them. ") * 3
        send("run.started")
        time.sleep(4)
        send("tool.progress", tool_name="_thinking", delta=thought[:500])
        send("tool.started", tool_name="terminal", preview="ls -la ~")
        time.sleep(5)
        send("tool.completed", tool_name="terminal", preview="notes  storage  backup.sh")
        reply = ("This is a practice Hermes, so every answer is this one. " if PHONE else "") + "Your home folder has **notes**, **storage** and `backup.sh`. Nothing else is taking up room."
        for w in reply.split(" "):
            send("assistant.delta", delta=w + " ")
            time.sleep(0.12)
        c["messages"] += [
            dict(role="assistant", content="", reasoning=thought, timestamp=start + 4,
                 tool_calls=[{"function": {"name": "terminal", "arguments": '{"command": "ls -la ~"}'}}]),
            dict(role="tool", content="notes  storage  backup.sh", timestamp=start + 9),
            dict(role="assistant", content=reply, timestamp=time.time())]
        c["last_active"] = time.time()
        send("done")
        self.close_connection = True


for port in [int(sys.argv[2])] if PHONE else (8652, 8653):
    s = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    threading.Thread(target=s.serve_forever, daemon=not PHONE and port != 8653).start()
print("fake Hermes is up", flush=True)
