"""Minimal OpenAI-compatible chat server for smoke tests: python3 mockllm.py PORT LOGFILE.
Turn 1 asks for a terminal tool call; once a tool result is in the history: reply with text quoting it. Logs requests."""
import json, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
LOG = open(sys.argv[2], "a")

def pick_tool(tools):
    names = [t.get("function", {}).get("name") for t in tools or []]
    for n in ("terminal", "shell", "bash", "execute_command"):
        if n in names: return n
    return names[0] if names else None

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def _send(self, code, obj=None, ctype="application/json", raw=None):
        body = raw if raw is not None else json.dumps(obj).encode()
        self.send_response(code); self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        LOG.write(f"GET {self.path}\n"); LOG.flush()
        self._send(200, {"object": "list", "data": [{"id": "mock-1", "object": "model", "owned_by": "mock", "context_length": 131072}]})
    def do_POST(self):
        n = int(self.headers.get("Content-Length", 0)); req = json.loads(self.rfile.read(n) or b"{}")
        msgs = req.get("messages", []); tools = req.get("tools")
        LOG.write(f"POST {self.path} stream={req.get('stream')} msgs={len(msgs)} tools={[t.get('function',{}).get('name') for t in tools or []]}\n"); LOG.flush()
        tool_results = [m for m in msgs if m.get("role") == "tool"]
        tname = pick_tool(tools)
        if tool_results or not tname:
            out = str(tool_results[-1].get("content"))[:400] if tool_results else "no tools offered"
            msg = {"role": "assistant", "content": "MOCK-DONE tool said: " + out}; finish = "stop"
        else:
            args = {"command": "uname -m; echo $PREFIX; python3 -c 'import sys;print(sys.platform)' 2>&1; echo lemux-ok > lemux-proof.txt; cat lemux-proof.txt"}
            msg = {"role": "assistant", "content": None, "tool_calls": [{"id": "call_1", "type": "function", "function": {"name": tname, "arguments": json.dumps(args)}}]}; finish = "tool_calls"
        usage = {"prompt_tokens": 10, "completion_tokens": 5, "total_tokens": 15}
        if req.get("stream"):
            self.send_response(200); self.send_header("Content-Type", "text/event-stream"); self.end_headers()
            delta = dict(msg)
            if "tool_calls" in delta: delta["tool_calls"] = [dict(tc, index=0) for tc in delta["tool_calls"]]
            for ch in ({"index": 0, "delta": delta, "finish_reason": None}, {"index": 0, "delta": {}, "finish_reason": finish}):
                self.wfile.write(b"data: " + json.dumps({"id": "c1", "object": "chat.completion.chunk", "created": int(time.time()), "model": "mock-1", "choices": [ch]}).encode() + b"\n\n")
            self.wfile.write(b"data: " + json.dumps({"id": "c1", "object": "chat.completion.chunk", "created": int(time.time()), "model": "mock-1", "choices": [], "usage": usage}).encode() + b"\n\n")
            self.wfile.write(b"data: [DONE]\n\n"); self.wfile.flush()
        else:
            self._send(200, {"id": "c1", "object": "chat.completion", "created": int(time.time()), "model": "mock-1", "choices": [{"index": 0, "message": msg, "finish_reason": finish}], "usage": usage})

ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
