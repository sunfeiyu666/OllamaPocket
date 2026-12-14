"""Build local Ollama chat prompts from authenticated, structured client data."""
import re


class PromptBuilder:
    CONTEXT = 8192
    LIMITS = {"name": 32, "personality": 400, "background": 1000, "greeting": 600, "scene": 400}
    DRIFT = re.compile(r"^作为(?:一个|一名)?(?:AI|人工智能|语言模型|大语言模型)", re.I)

    @staticmethod
    def estimate(text):
        # Leave room for the chat template. No shared tokenizer across local models.
        ascii_count = sum(c.isascii() for c in text)
        return 12 + (ascii_count + 2) // 3 + ((len(text) - ascii_count) * 3 + 1) // 2

    @classmethod
    def build(cls, msg, clean):
        mode = msg.get("mode")
        if mode not in ("chat", "role"):
            raise ValueError("不支持的聊天模式")
        role = mode == "role"
        system = "你是随问，一位实用、清晰、准确的助手。默认使用用户的语言回答，遇到不确定的事情请说明。"
        reminder = ""
        if role:
            profile = msg.get("character")
            if not isinstance(profile, dict):
                raise ValueError("请先选择角色")
            fields = {}
            for key, size in cls.LIMITS.items():
                value = profile.get(key, "")
                if not isinstance(value, str) or len(value) > size:
                    raise ValueError("请检查角色资料的长度")
                fields[key] = value.strip()
            name = fields["name"]
            length = profile.get("length", 150)
            if not name or type(length) is not int or not 20 <= length <= 1000:
                raise ValueError("请检查角色名和回复字数")
            perspective = profile.get("perspective")
            if perspective not in (None, "first", "third"):
                raise ValueError("请检查叙述视角")
            narration = ""
            if perspective == "first":
                narration = "动作和旁白采用角色第一人称，用「我」指代角色自身。"
            elif perspective == "third":
                narration = f"动作和旁白采用第三人称，用「{name}」或第三人称代词指代角色。"
            system = (
                f"你正在与用户进行虚构角色扮演。你扮演{name}，始终以这个角色的身份自然回应。\n"
                f"性格：{fields['personality']}\n背景：{fields['background']}\n"
                f"对话最初你说过：{fields['greeting']}\n"
                "承接已经发生的情节，不重复开场白，不替用户决定言行。"
                f"{narration}角色说出口的台词用中文双引号包住，台词内自然使用人称。"
                "不要添加角色名前缀、解释设定或用助手身份开场。")
            reminder = (f"你仍是{name}。当前场景：{fields['scene'] or '延续最近的情节'}。"
                        f"本轮用约{length}个汉字自然回复，保持角色的语气。{narration}")
        latest = clean[-1]
        budget = cls.CONTEXT - 3072 - 160
        for text in (system, reminder, latest["content"]):
            budget -= cls.estimate(text)
        if budget < 0:
            raise ValueError("当前输入和角色设定过长，请缩短后重试")
        # Keep complete turns, preserving the newest contiguous suffix.
        start = len(clean) - 1
        while start >= 2:
            pair = clean[start - 2:start]
            if [m["role"] for m in pair] != ["user", "assistant"]:
                raise ValueError("历史消息顺序异常")
            cost = sum(cls.estimate(m["content"]) for m in pair)
            if cost > budget:
                break
            start -= 2
            budget -= cost
        messages = [{"role": "system", "content": system}, *clean[start:-1]]
        if reminder:
            messages.append({"role": "system", "content": reminder})
        messages.append(latest)
        return messages, {"temperature": 0.85 if role else 0.35, "num_ctx": cls.CONTEXT, "num_predict": 3072}

    @classmethod
    def opening(cls, text):
        """Return wait, retry or send. Do not buffer normal dialogue after the first character."""
        prefix = re.sub(r"[\s*，,]", "", text[:48])
        if cls.DRIFT.match(prefix):
            return "retry"
        if len(text) < 24 and (not prefix or prefix == "作" or prefix.startswith("作为")):
            return "wait"
        return "send"
