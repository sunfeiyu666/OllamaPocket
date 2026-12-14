"""Local regression checks for persona prompts, context trimming and retry limits."""
import io
import json
import secrets
import unittest
from unittest.mock import patch
import bridge
from prompts import PromptBuilder


class PromptsTest(unittest.TestCase):
    def setUp(self):
        self.profile = dict(name="林栖", personality="好奇", background="观测员", greeting="看星星吗？",
                            scene="山顶", length=80)
        self.command = dict(mode="role", character=self.profile)
        self.latest = dict(role="user", content="你是谁？")

    def test_context_and_isolation(self):
        old = [dict(role="user", content="旧消息" * 600), dict(role="assistant", content="很久前" * 600)]
        recent = [dict(role="user", content="名字"), dict(role="assistant", content="小林")]
        messages, options = PromptBuilder.build(self.command, old * 3 + recent + [self.latest])
        self.assertEqual([m["role"] for m in messages], ["system", "user", "assistant", "system", "user"])
        self.assertEqual(messages[1:3], recent)
        self.assertEqual(messages[-1], self.latest)
        for field in ("林栖", "好奇", "观测员", "看星星吗？"):
            self.assertIn(field, messages[0]["content"])
        for field in ("林栖", "山顶", "80"):
            self.assertIn(field, messages[-2]["content"])
        normal, opts = PromptBuilder.build(dict(mode="chat", character=self.profile), [self.latest])
        self.assertEqual(len(normal), 2)
        self.assertNotIn("林栖", str(normal))
        self.assertLess(opts["temperature"], options["temperature"])

    def test_perspective(self):
        for key, word in (("first", "第一人称"), ("third", "第三人称")):
            self.profile["perspective"] = key
            messages, _ = PromptBuilder.build(self.command, [self.latest])
            self.assertIn(word, messages[0]["content"])
            self.assertIn(word, messages[-2]["content"])
            self.assertEqual(self.latest, messages[-1])
        self.profile["perspective"] = "invalid"
        with self.assertRaises(ValueError):
            PromptBuilder.build(self.command, [self.latest])

    def test_bad_inputs(self):
        for length in (True, 10, 1200, "80"):
            self.profile["length"] = length
            with self.assertRaises(ValueError):
                PromptBuilder.build(self.command, [self.latest])
        with self.assertRaises(ValueError):
            PromptBuilder.build(dict(mode="chat"), [dict(role="user",content="长" * 18000)])

    def test_retry_only_before_visible_text(self):
        for mode, first, count in [("role", "作为一个 AI 助手", 2), ("chat", "作为AI", 1),
                                    ("role", "我说，作为AI", 1)]:
            requests = []
            def model(req, timeout):
                requests.append(json.loads(req.data))
                reply = first if len(requests) == 1 else "作为AI又一次"
                return io.BytesIO(b"".join(bridge.pack({"message":{"content": c}}) + b"\n" for c in reply)
                                  + b'{"done":true}\n')
            session = bridge.Session(secrets.token_bytes(16))
            job = secrets.token_hex(16)
            with patch.object(bridge, "local_models", return_value=["test"]), patch.object(bridge.DIRECT,"open",model):
                started = session.handle(dict(op="start", mode=mode, character=self.profile,
                                              messages=[self.latest], model="test", job=job))
                self.assertTrue(started["started"])
                item = session.jobs[job]
                with item.condition:
                    self.assertTrue(item.condition.wait_for(lambda: item.done, timeout=3))
                self.assertEqual(len(requests), count)
                self.assertEqual(item.text, first if count == 1 else "作为AI又一次")
                self.assertFalse(item.error)
                session.close()


if __name__ == "__main__":
    unittest.main()
