"""Private, encrypted chat gateway. Only the local Ollama API is a model source."""
import base64
import collections
import concurrent.futures
import hashlib
import hmac
import http.client
import http.server
import json
import logging
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import threading
import time
import urllib.request

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from prompts import PromptBuilder

HERE = Path(__file__).resolve().parent
DIRECT = urllib.request.build_opener(urllib.request.ProxyHandler({}))
LOCAL = "http://127.0.0.1:11434"
HOST = re.compile(r"https://[a-z0-9-]+(?:\.app)?\.lhr\.life")
ACTIVE = threading.BoundedSemaphore(1)
LOG = logging.getLogger("suiwen.link")
LOG.addHandler(logging.NullHandler())
DISCONNECT_GRACE = 180
RETENTION = 600


def pack(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":")).encode()


def derive(key, usage):
    return hmac.digest(key, ("suiwen-v1/" + usage).encode(), "sha256")


def encrypt(key, usage, obj):
    nonce = secrets.token_bytes(12)
    body = AESGCM(derive(key, usage)).encrypt(nonce, pack(obj), None)
    return base64.b64encode(nonce + body)


def decrypt(key, usage, message):
    raw = base64.b64decode(message, validate=True)
    if len(raw) < 29:
        raise ValueError("short envelope")
    return json.loads(AESGCM(derive(key, usage)).decrypt(raw[:12], raw[12:], None))


def discovery(key):
    return "https://ntfy.sh/sw-" + derive(key, "address").hex()[:40]


def announce(key, url):
    data = encrypt(key, "location", {"url": url, "ts": int(time.time())})
    request = urllib.request.Request(discovery(key), data, headers={
        "X-Firebase": "no", "Content-Type": "text/plain"
    })
    with DIRECT.open(request, timeout=12) as response:
        return response.status == 200


def local_models():
    with DIRECT.open(LOCAL + "/api/tags", timeout=5) as response:
        entries = json.load(response)["models"]
    return [m["name"] for m in entries if not m.get("remote_host") and
            not m.get("remote_model") and not m["name"].endswith((":cloud", "-cloud"))]


def thinking_support(model):
    """Use model metadata first. Older Ollama releases only report capabilities."""
    request = urllib.request.Request(LOCAL + "/api/show", pack({"model": model}),
                                     headers={"Content-Type": "application/json"})
    with DIRECT.open(request, timeout=4) as response:
        info = json.load(response)
    options = (info.get("thinking") or {}).get("values")
    if isinstance(options, list):
        return ([v for v in options if isinstance(v, bool) or
                 isinstance(v, str) and 0 < len(v) <= 40], False)
    if "thinking" not in info.get("capabilities", []):
        # Some imported Gemma 4 GGUFs expose the template control but Ollama
        # rejects think=true. Use only the model's own system turn in that case.
        template = info.get("template") or ""
        if ((info.get("details") or {}).get("family") == "gemma4" and
                "enable_thinking" in template and "<|think|>" in template):
            return [False, True], True
        return [], False
    if "gpt-oss" in model.lower():
        return ["low", "medium", "high"], False
    return [False, True], False


class Generation:
    def __init__(self):
        self.condition = threading.Condition()
        self.text = ""
        self.thinking = ""
        self.done = False
        self.error = ""
        self.stopped = threading.Event()
        self.last_seen = time.monotonic()
        self.metrics = {}

    def append(self, content, thinking):
        if content or thinking:
            with self.condition:
                self.text += content
                self.thinking += thinking
                self.condition.notify_all()

    def run(self, payload, role=False):
        try:
            for attempt in range(2):
                if self.stopped.is_set():
                    return
                guard = role and attempt == 0
                pending = ""
                retry = False
                request = urllib.request.Request(LOCAL + "/api/chat", pack(payload),
                                                 headers={"Content-Type": "application/json"})
                with DIRECT.open(request, timeout=150) as response:
                    for line in response:
                        if self.stopped.is_set() or time.monotonic() - self.last_seen > DISCONNECT_GRACE:
                            break
                        event = json.loads(line)
                        if "error" in event:
                            raise ValueError("model error")
                        message = event.get("message", {})
                        content = message.get("content") or ""
                        thinking = message.get("thinking") or ""
                        if guard:
                            pending += content
                            decision = PromptBuilder.opening(pending)
                            if decision == "retry":
                                retry = True
                                break
                            guard = decision == "wait" and not event.get("done")
                            content = "" if guard else pending
                        self.append(content, thinking)
                        if event.get("done"):
                            self.metrics = {k: event[k] for k in ("eval_count", "eval_duration",
                                            "prompt_eval_count", "load_duration", "total_duration")
                                            if type(event.get(k)) is int and event[k] >= 0}
                            return
                if not retry:
                    if not self.stopped.is_set():
                        self.error = "生成已中断，请重试"
                    break
                payload["messages"][0]["content"] += "\n直接从角色当下的动作或台词开始，不做自我介绍。"
        except Exception as exc:
            LOG.warning("Ollama generation error: %s", type(exc).__name__)
            self.error = "模型暂时无法生成，请检查电脑上的 Ollama 或切换模型"
        finally:
            ACTIVE.release()
            with self.condition:
                self.done = True
                self.condition.notify_all()

    def snapshot(self, immediate=False):
        self.last_seen = time.monotonic()
        with self.condition:
            before = len(self.text) + len(self.thinking)
            if not self.done and not immediate:
                self.condition.wait_for(lambda: self.done or len(self.text) + len(self.thinking) > before, 6)
            return {"text": self.text, "thinking": self.thinking, "done": self.done,
                    "error": self.error, "metrics": self.metrics if self.done else {}}

    def resume_cursor(self, cursor):
        with self.condition:
            if (isinstance(cursor, list) and len(cursor) == 2
                    and all(type(v) is int and v >= 0 for v in cursor)
                    and cursor[0] <= len(self.text) and cursor[1] <= len(self.thinking)):
                return tuple(cursor)
            return 0, 0

    def deltas(self, answer=0, thought=0):
        # Flush the first token immediately. Coalesce fast tokens in a short window.
        while True:
            with self.condition:
                self.last_seen = time.monotonic()
                self.condition.wait_for(lambda: self.done or self.stopped.is_set() or
                                        len(self.text) > answer or len(self.thinking) > thought, 5)
                end = self.done or self.stopped.is_set()
                frame = {"text": self.text[answer:], "thinking": self.thinking[thought:],
                         "done": end, "error": self.error}
                if end:
                    frame["metrics"] = self.metrics
                answer, thought = len(self.text), len(self.thinking)
            yield frame
            if end:
                return
            if answer or thought:
                self.stopped.wait(.035)


class Session:
    def __init__(self, key):
        self.key = key
        self.lock = threading.Lock()
        self.seen = {}
        self.modes = {}
        self.modes_until = 0
        self.model_lock = threading.Lock()
        self.last_contact = 0
        self.warming = threading.Lock()
        self.jobs = {}
        self.limit = collections.deque()
        self.closed = threading.Event()
        self.tunnel = None

    def close(self):
        self.closed.set()
        if self.tunnel is not None and self.tunnel.poll() is None:
            self.tunnel.terminate()
        with self.lock:
            for job in self.jobs.values():
                job.stopped.set()

    def authenticate(self, raw):
        msg = decrypt(self.key, "request", raw)
        if not isinstance(msg, dict) or not isinstance(msg.get("ts"), int):
            raise ValueError()
        nonce = msg.get("id")
        now = int(time.time())
        if not isinstance(nonce, str) or not re.fullmatch("[0-9a-f]{32}", nonce):
            raise ValueError()
        if abs(msg["ts"] - now) > 180:
            raise ValueError()
        with self.lock:
            self.seen = {k: v for k, v in self.seen.items() if v >= now}
            while self.limit and self.limit[0] < now - 60:
                self.limit.popleft()
            if nonce in self.seen or self.closed.is_set() or len(self.limit) >= 240:
                raise ValueError()
            self.seen[nonce] = msg["ts"] + 180
            self.limit.append(now)
            self.last_contact = time.monotonic()
        return msg

    def model_info(self, models):
        with self.model_lock:
            if time.monotonic() < self.modes_until and set(self.modes) == set(models):
                return self.modes
            def inspect(name):
                try:
                    return thinking_support(name)
                except (OSError, ValueError, http.client.HTTPException):
                    return None
            with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
                modes = dict(zip(models, pool.map(inspect, models)))
            self.modes = {k: v for k, v in modes.items() if v is not None}
            self.modes_until = time.monotonic() + 60
            return self.modes

    def handle(self, msg):
        op = msg.get("op")
        if op == "models":
            try:
                models = local_models()
            except (OSError, ValueError, http.client.HTTPException):
                if msg.get("client") == 2:
                    return {"models": [], "offline": True, "tuning": 1}
                raise
            modes = self.model_info(models)
            return {"models": models, "thinking": {k: v[0] for k, v in modes.items()},
                    "stream": 1, "resume": True, "roles": 1, "tuning": 1}
        if op == "warm":
            model = msg.get("model")
            if not isinstance(model, str) or model not in local_models():
                return {"error": "请刷新模型列表"}
            if not self.warming.acquire(blocking=False):
                return {"error": "已有模型正在预热"}
            try:
                payload = {"model": model, "stream": False, "keep_alive": "15m"}
                request = urllib.request.Request(LOCAL + "/api/chat", pack(payload),
                                                 headers={"Content-Type": "application/json"})
                with DIRECT.open(request, timeout=85) as response:
                    if not json.load(response).get("done"):
                        return {"error": "模型预热未完成"}
                return {"ready": True}
            finally:
                self.warming.release()
        job_id = msg.get("job")
        if not isinstance(job_id, str) or not re.fullmatch("[0-9a-f]{32}", job_id):
            return {"error": "请求格式错误"}
        with self.lock:
            self.jobs = {k: v for k, v in self.jobs.items()
                         if not v.done or time.monotonic() - v.last_seen < RETENTION}
            job = self.jobs.get(job_id)
        if op == "stop" and job:
            job.stopped.set()
            with job.condition:
                job.condition.notify_all()
            return {"done": True}
        if op == "poll" and job:
            if msg.get("stream") == 1:
                # A validated cursor skips data already acknowledged by this phone.
                # A resume request can never create a second generation.
                LOG.info("Resuming existing stream")
                return {"started": True}
            return job.snapshot(immediate=msg.get("immediate") is True)
        if op != "start":
            return {"error": "电脑上已找不到这次回答，请重新发送问题", "code": "expired"}
        if job:
            return {"started": True}
        model, messages = msg.get("model"), msg.get("messages")
        if model not in local_models():
            return {"error": "电脑上没有这个模型，请刷新模型列表"}
        if not isinstance(messages, list) or not 1 <= len(messages) <= 40:
            return {"error": "消息数量异常"}
        clean = []
        for m in messages:
            if (not isinstance(m, dict) or m.get("role") not in ("user", "assistant")
                    or not isinstance(m.get("content"), str)):
                return {"error": "消息格式异常"}
            clean.append({"role": m["role"], "content": m["content"]})
        if clean[-1]["role"] != "user" or sum(len(m["content"]) for m in clean) > 24000:
            return {"error": "请缩短消息后重试"}
        payload = {"model": model, "messages": clean, "stream": True,
                   "options": {"num_predict": 3072}}
        if "mode" in msg:
            try:
                clean, options = PromptBuilder.build(msg, clean)
            except ValueError as error:
                return {"error": str(error)}
            payload.update(messages=clean, options=options)
        overrides = msg.get("parameters", {})
        limits = {"temperature": (0, 2), "top_p": (0.01, 1), "top_k": (1, 100),
                  "repeat_penalty": (0.5, 2), "num_predict": (128, 3072)}
        if not isinstance(overrides, dict):
            return {"error": "模型参数格式错误"}
        for name, value in overrides.items():
            if (name not in limits or type(value) not in (float, int)
                    or not limits[name][0] <= value <= limits[name][1]
                    or (name in ("top_k", "num_predict") and type(value) is not int)):
                return {"error": "模型参数超出范围，请恢复默认设置"}
            payload["options"][name] = value
        if msg.get("warm") is True:
            payload["keep_alive"] = "15m"
        if "think" in msg:
            mode = msg["think"]
            values, use_template = self.modes.get(model) or thinking_support(model)
            if not any(type(mode) is type(v) and mode == v for v in values):
                return {"error": "此模型不支持该思考选项，请刷新模型列表"}
            if use_template and mode:
                if clean[0]["role"] == "system":
                    clean[0]["content"] = "<|think|>\n" + clean[0]["content"]
                else:
                    clean.insert(0, {"role": "system", "content": "<|think|>"})
            else:
                payload["think"] = mode
        elif model.startswith("qwen3.5:"):
            payload["think"] = False
        with self.lock:
            if job_id in self.jobs:
                return {"started": True}
            if self.closed.is_set() or not ACTIVE.acquire(blocking=False):
                return {"error": "电脑正在生成其他回答，请稍后重试"}
            job = self.jobs[job_id] = Generation()
            threading.Thread(target=job.run, args=(payload, msg.get("mode") == "role"), daemon=True).start()
        return {"started": True}


class Gateway(http.server.ThreadingHTTPServer):
    request_queue_size = 20
    daemon_threads = True

    def __init__(self, session):
        self.session = session
        self.slots = threading.BoundedSemaphore(16)
        super().__init__(("127.0.0.1", 0), Handler)

    def process_request(self, request, address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        request.settimeout(12)
        super().process_request(request, address)

    def process_request_thread(self, request, address):
        try:
            super().process_request_thread(request, address)
        finally:
            self.slots.release()

    def handle_error(self, request, client_address):
        pass


class Handler(http.server.BaseHTTPRequestHandler):
    server_version = "Suiwen"
    sys_version = ""
    disable_nagle_algorithm = True

    def log_message(self, *args):
        pass

    def reply(self, status, data=b"", mime="application/octet-stream"):
        self.send_response(status)
        self.send_header("Content-Type", mime)
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        self.reply(404)

    def stream_job(self, session, msg):
        with session.lock:
            job = session.jobs.get(msg["job"])
        if job is None:
            return self.reply(404)
        self.protocol_version = "HTTP/1.1"
        self.close_connection = True
        self.send_response(200)
        self.send_header("Transfer-Encoding", "chunked")
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-store, no-transform")
        self.send_header("X-Accel-Buffering", "no")
        self.send_header("Connection", "close")
        self.end_headers()
        def chunk(data):
            self.wfile.write(b"%x\r\n" % len(data) + data + b"\r\n")
            self.wfile.flush()

        chunk(b": ready\n\n")
        initial = 0
        resume = msg.get("op") == "poll" and "cursor" in msg
        cursor = job.resume_cursor(msg.get("cursor")) if resume else (0, 0)
        if msg.get("ack") is True or resume:
            # Establish job ownership even during a long model cold start.
            ack = {"id": msg["id"], "seq": 0, "text": "", "thinking": "", "done": False}
            if resume:
                ack["cursor"] = cursor
            chunk(b"data: " + encrypt(session.key, "stream", ack) + b"\n\n")
            initial = 1
        for seq, frame in enumerate(job.deltas(*cursor), initial):
            if session.closed.is_set():
                return
            frame.update(id=msg["id"], seq=seq)
            chunk(b"data: " + encrypt(session.key, "stream", frame) + b"\n\n")
        chunk(b"")

    def do_POST(self):
        if self.path != "/chat":
            return self.reply(404)
        session = self.server.session
        try:
            length = int(self.headers.get("Content-Length", 0))
            if length < 40 or length > 180000 or self.headers.get("Transfer-Encoding"):
                raise ValueError()
            msg = session.authenticate(self.rfile.read(length))
        except (ValueError, InvalidTag, RecursionError, socket.timeout):
            return self.reply(403)
        try:
            result = session.handle(msg)
        except Exception:
            result = {"error": "电脑上的 Ollama 未响应，请确认它正在运行"}
        if session.closed.is_set():
            return self.reply(403)
        if msg.get("op") in ("start", "poll") and msg.get("stream") == 1 and result.get("started"):
            try:
                return self.stream_job(session, msg)
            except OSError as exc:
                LOG.info("Stream interrupted: %s", type(exc).__name__)
                return
        result["id"] = msg["id"]
        self.reply(200, encrypt(session.key, "reply", result))


def connect_tunnel(port):
    ssh = Path(os.environ["WINDIR"]) / "System32/OpenSSH/ssh.exe"
    return subprocess.Popen([
        str(ssh), "-F", "none", "-T", "-o", "UserKnownHostsFile=known_hosts",
        "-o", "BatchMode=yes", "-o", "StrictHostKeyChecking=yes",
        "-o", "HostKeyAlgorithms=ssh-ed25519", "-o", "PreferredAuthentications=none",
        "-o", "ConnectTimeout=15", "-o", "ExitOnForwardFailure=yes",
        "-o", "ServerAliveInterval=5", "-o", "ServerAliveCountMax=3",
        "-R", f"80:127.0.0.1:{port}", "nokey@localhost.run", "--", "--output", "json"
    ], cwd=HERE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL,
        creationflags=subprocess.CREATE_NO_WINDOW, text=True, errors="replace")


def monitor(session, report):
    with Gateway(session) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        retry = 2
        while not session.closed.is_set():
            report("连接中", "")
            started = time.monotonic()
            LOG.info("Opening tunnel")
            try:
                with connect_tunnel(server.server_port) as tunnel:
                    session.tunnel = tunnel
                    addresses = collections.deque(maxlen=1)

                    def receive(process, output):
                        for line in process.stdout:
                            match = HOST.search(line)
                            if match:
                                output.append(match[0])

                    threading.Thread(target=receive, args=(tunnel, addresses), daemon=True).start()
                    next_publish = 0
                    publish_delay = 4
                    url = ""
                    try:
                        while tunnel.poll() is None and not session.closed.wait(0.4):
                            if addresses and addresses[-1] != url:
                                url = addresses[-1]
                                next_publish = 0
                                publish_delay = 4
                                LOG.info("Tunnel ready, syncing address")
                                report("正在同步地址", url)
                            if not url and time.monotonic() - started > 25:
                                LOG.warning("No tunnel address received")
                                break
                            if url and time.monotonic() >= next_publish:
                                try:
                                    if not announce(session.key, url):
                                        raise OSError("address not accepted")
                                    next_publish = time.monotonic() + 3 * 3600
                                    publish_delay = 4
                                    LOG.info("Address synced")
                                    report("已连接", url)
                                except (OSError, http.client.HTTPException) as exc:
                                    LOG.warning("Address sync failed: %s", type(exc).__name__)
                                    report("地址同步重试中", url)
                                    next_publish = time.monotonic() + publish_delay
                                    publish_delay = min(publish_delay * 2, 45)
                    finally:
                        if tunnel.poll() is None:
                            tunnel.terminate()
            except (OSError, subprocess.SubprocessError) as exc:
                LOG.warning("Tunnel failed: %s", type(exc).__name__)
            if not session.closed.is_set():
                if time.monotonic() - started > 60:
                    retry = 2
                LOG.warning("Tunnel ended, retry in %ds", retry)
                report(f"隧道断开，{retry} 秒后重连", "")
                session.closed.wait(retry)
                retry = min(15, retry * 2)
        server.shutdown()
        LOG.info("Remote connection stopped")
