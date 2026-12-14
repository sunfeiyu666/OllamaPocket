"""Local regression tests for the chat bridge. No Ollama or tunnel required."""
import io
import json
import secrets
import threading
import time
import unittest
import urllib.request
from unittest.mock import patch

import bridge


class StreamingTest(unittest.TestCase):
    def setUp(self):
        self.key = secrets.token_bytes(16)
        self.session = bridge.Session(self.key)
        self.gateway = bridge.Gateway(self.session)
        self.client = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        self.url = f"http://127.0.0.1:{self.gateway.server_port}/chat"
        threading.Thread(target=self.gateway.serve_forever, args=(.02,), daemon=True).start()
        self.requests = []
        self.release = threading.Event()

    def tearDown(self):
        self.release.set()
        self.session.close()
        self.gateway.shutdown()
        self.gateway.server_close()

    def local(self, req, timeout):
        if isinstance(req, str):
            return io.BytesIO(bridge.pack({"models": [{"name":"test"}, {"name":"hidden:cloud"}]}))
        body = json.loads(req.data)
        if req.full_url.endswith("/api/show"):
            return io.BytesIO(bridge.pack({"thinking":{"values":[False, True]}}))
        self.requests.append(body)
        if "messages" not in body:
            return io.BytesIO(bridge.pack({"done":True}))

        def tokens():
            if body.get("think"):
                yield bridge.pack({"message":{"thinking":"part"}})
                if not self.release.wait(timeout=4):
                    raise TimeoutError()
            for word in ("你", "好"):
                yield bridge.pack({"message":{"content":word}})
            yield bridge.pack({"done":True})

        from contextlib import nullcontext
        return nullcontext(tokens())

    def post(self, **msg):
        self.identity = secrets.token_hex(16)
        msg.update(id=self.identity, ts=int(time.time()))
        return self.client.open(self.url, bridge.encrypt(self.key, "request", msg), timeout=5)

    def call(self, **msg):
        with self.post(**msg) as r:
            data = bridge.decrypt(self.key, "reply", r.read())
            self.assertEqual(data["id"], self.identity)
            return data

    def test_live_then_resume(self):
        with patch.object(bridge.DIRECT, "open", self.local):
            info = self.call(op="models")
            self.assertEqual(info["models"], ["test"])
            self.assertEqual(info["thinking"]["test"], [False, True])
            job = secrets.token_hex(16)
            start = dict(op="start", model="test", job=job, think=True,
                         messages=[{"role":"user", "content":"hi", "thinking":"private"}])
            with self.post(**start, stream=1) as r:
                self.assertEqual(r.headers.get_content_type(), "text/event-stream")
                frames = []
                for line in r:
                    if not line.startswith(b"data: "):
                        continue
                    data = bridge.decrypt(self.key, "stream", line[6:].strip())
                    self.assertEqual(data["id"], self.identity)
                    self.assertEqual(data["seq"], len(frames))
                    if not frames:
                        self.assertEqual(data["thinking"], "part")
                        self.assertFalse(data["done"])
                        self.release.set()
                    frames.append(data)
                self.assertTrue(frames[-1]["done"])
                self.assertEqual("".join(f["text"] for f in frames), "你好")
            self.assertTrue(self.call(**start)["started"])
            snap = self.call(op="poll", job=job)
            self.assertEqual((snap["thinking"], snap["text"]), ("part", "你好"))
            self.assertEqual(len(self.requests), 1)
            self.assertNotIn("thinking", self.requests[0]["messages"][0])

    def test_options_and_legacy_poll(self):
        with patch.object(bridge.DIRECT, "open", self.local):
            self.assertIn("error", self.call(op="warm", model="hidden:cloud"))
            self.assertTrue(self.call(op="warm", model="test")["ready"])
            self.assertEqual(self.requests[0]["keep_alive"], "15m")
            job = secrets.token_hex(16)
            args = dict(op="start", model="test", job=job, messages=[{"role":"user","content":"hi"}])
            self.assertIn("error", self.call(**args, think=1))
            self.assertTrue(self.call(**args, think=False)["started"])
            for _ in range(5):
                final = self.call(op="poll", job=job)
                if final["done"]:
                    break
            self.assertTrue(final["done"])
            self.assertFalse(self.requests[1]["think"])
            self.assertEqual((final["thinking"], final["text"]), ("", "你好"))

    def test_gemma_template(self):
        def metadata(req, timeout):
            if not isinstance(req, str) and req.full_url.endswith("/api/show"):
                return io.BytesIO(bridge.pack({"details": {"family": "gemma4"},
                    "template": "{% if enable_thinking %}<|think|>{% endif %}"}))
            return self.local(req, timeout)

        with patch.object(bridge.DIRECT, "open", metadata):
            self.assertEqual(self.call(op="models")["thinking"]["test"], [False, True])
            for mode in (True, False):
                job = secrets.token_hex(16)
                messages = [{"role":"user", "content":"hi"}]
                self.assertTrue(self.call(op="start", model="test", job=job,
                                          messages=messages, think=mode)["started"])
                for _ in range(5):
                    if self.call(op="poll", job=job)["done"]:
                        break
                payload = self.requests[-1]
                if mode:
                    self.assertNotIn("think", payload)
                    self.assertEqual(payload["messages"], [{"role":"system", "content":"<|think|>"}]+messages)
                else:
                    self.assertIs(payload["think"], False)
                    self.assertEqual(payload["messages"], messages)

    def test_disconnect_during_thinking_then_stream_same_job(self):
        with patch.object(bridge.DIRECT, "open", self.local):
            job = secrets.token_hex(16)
            msg = dict(op="start", job=job, model="test", think=True, stream=1, ack=True,
                       messages=[{"role":"user", "content":"hi"}])
            def frames(response):
                seq = 0
                for line in response:
                    if line.startswith(b"data: "):
                        frame = bridge.decrypt(self.key, "stream", line[6:].strip())
                        self.assertEqual((frame["id"], frame["seq"]), (self.identity, seq))
                        seq += 1
                        yield frame

            with self.post(**msg) as r:
                stream = frames(r)
                self.assertEqual(next(stream)["text"], "")
                self.assertEqual(next(stream)["thinking"], "part")
            # Losing the socket must not stop Ollama or submit a second prompt.
            with self.post(op="poll", job=job, stream=1) as r:
                stream = frames(r)
                self.assertEqual(next(stream)["thinking"], "part")
                self.release.set()
                rest = list(stream)
            self.assertTrue(rest[-1]["done"])
            self.assertEqual("".join(f["text"] for f in rest), "你好")
            self.assertEqual(len(self.requests), 1)
            self.assertEqual(self.call(op="poll", job=job, immediate=True)["text"], "你好")
            self.session.jobs[job].last_seen -= bridge.RETENTION + 1
            expired = self.call(op="poll", job=job, stream=1)
            self.assertEqual(expired["code"], "expired")
            self.assertEqual(len(self.requests), 1)


if __name__ == "__main__":
    unittest.main()
