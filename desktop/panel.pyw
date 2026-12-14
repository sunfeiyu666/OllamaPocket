import os
import logging
from logging.handlers import RotatingFileHandler
import sys
import queue
import threading
import time
import tkinter as tk
from pathlib import Path
from tkinter import messagebox

HERE = Path(__file__).resolve().parent
if (HERE / "qrcode.zip").is_file():
    sys.path.insert(0, str(HERE / "qrcode.zip"))
import qrcode
import win32crypt
from PIL import ImageTk
from bridge import Session, monitor, local_models, secrets

STORE = Path(os.environ["LOCALAPPDATA"]) / "Suiwen"
STORE.mkdir(exist_ok=True)
SECRET = STORE / "pairing.bin"
LINK_LOG = STORE / "connection.log"
GREEN = "#11685b"
INK = "#17332f"
SOFT = "#526b66"
BG = "#f1f5f2"
FONT = "Microsoft YaHei UI"


def new_key():
    value = secrets.token_bytes(16)
    temporary = SECRET.with_suffix(".new")
    temporary.write_bytes(win32crypt.CryptProtectData(value, "Suiwen", None, None, None, 1))
    temporary.replace(SECRET)
    return value


def read_key():
    if SECRET.exists():
        data = win32crypt.CryptUnprotectData(SECRET.read_bytes(), None, None, None, 1)[1]
        if len(data) != 16:
            raise ValueError("invalid key")
        return data
    return new_key()


def label(parent, text, size=10, color=SOFT, bold=False, **kw):
    return tk.Label(parent, text=text, font=(FONT, size, "bold" if bold else "normal"),
                    fg=color, bg=parent["bg"], **kw)


def button(parent, text, command, main=False):
    return tk.Button(parent, text=text, command=command, font=(FONT, 10, "bold"),
                     bg=GREEN if main else "#e7efec", fg="white" if main else GREEN,
                     activebackground="#dcebe3", activeforeground=INK,
                     cursor="hand2", bd=0, padx=16, pady=9, relief="flat")


class Panel:
    def __init__(self, window):
        self.root = window
        window.title("随问  ·  电脑端")
        window.configure(bg=BG)
        window.resizable(False, False)
        window.protocol("WM_DELETE_WINDOW", self.close)
        self.session = None
        self.url = ""
        self.events = queue.Queue()
        self.rendered = None
        self.expiry = 0
        body = tk.Frame(window, bg=BG, padx=24, pady=18)
        body.pack()
        top = tk.Frame(body, bg=BG)
        top.pack(fill="x", pady=(0, 10))
        label(top, "随问", 22, INK, True).pack(side="left")
        self.status = label(top, "连接中", 10, GREEN, True)
        self.status.pack(side="right")
        self.ollama = label(body, "正在检查 Ollama…", 10)
        self.ollama.pack(anchor="w", pady=(0,12))
        self.last_phone = label(body, "", 9)
        self.last_phone.pack(anchor="w", pady=(0,6))
        button(body, "打开安卓安装包所在文件夹", lambda: os.startfile(str(HERE.parent))).pack(fill="x",pady=(0,12))
        self.card = tk.Frame(body, bg="white", padx=18, pady=12)
        self.card.pack(fill="x")
        self.caption = label(self.card, "", 10, INK, True, width=42)
        self.caption.pack()
        self.qr = tk.Canvas(self.card, bg="white", width=242, height=242, highlightthickness=0)
        self.qr.pack(pady=4)
        self.help = label(self.card, "", 10, SOFT, justify="center", height=2)
        self.help.pack()
        self.action = button(self.card, "", self.perform)
        self.action.pack(pady=(6,2))
        footer = tk.Frame(body, bg=BG)
        footer.pack(fill="x", pady=(15,0))
        button(footer, "撤销配对", self.revoke).pack(side="left")
        self.toggle = button(footer, "关闭远程连接", self.switch, True)
        self.toggle.pack(side="right")
        label(body, "使用时保持电脑联网、唤醒，窗口可最小化。", 9).pack(pady=(12,0))
        self.stop()
        self.refresh_models()
        self.tick()

    def start(self):
        try:
            session = self.session = Session(read_key())
        except Exception:
            messagebox.showerror("配对密钥不可用", "无法读取当前 Windows 账户的密钥。请先撤销配对，再重新开启。")
            return
        self.status.config(text="正在连接…")
        self.root.title("随问  ·  电脑端  ·  连接中")
        self.url = ""
        self.toggle.config(text="关闭远程连接")
        self.expiry = 0
        threading.Thread(target=monitor, args=(session, lambda status, url:
                         self.events.put((session, status, url))), daemon=True).start()

    def refresh_models(self):
        def check():
            try:
                count = len(local_models())
                result = f"Ollama 正在运行   ·   {count} 个本地模型"
            except Exception:
                result = "请先打开电脑上的 Ollama"
            self.events.put((None, result, ""))
        threading.Thread(target=check, daemon=True).start()
        self.root.after(12000, self.refresh_models)

    def perform(self):
        if not self.session:
            return
        if time.monotonic() >= self.expiry:
            self.expiry = time.monotonic() + 120
        else:
            self.expiry = 0

    def tick(self):
        while not self.events.empty():
            session, status, url = self.events.get()
            if session is None:
                self.ollama.config(text=status)
            elif session is self.session:
                self.url = url
                self.status.config(text="●  " + status)
                self.root.title("随问  ·  电脑端  ·  " + status)
        now = time.monotonic()
        contact = self.session.last_contact if self.session else 0
        if contact:
            elapsed = int(now-contact)
            note = "刚刚收到手机请求" if elapsed < 10 else f"上次手机请求 · {elapsed} 秒前"
        else:
            note = "等待已配对手机连接" if self.session else "远程连接已关闭"
        self.last_phone.config(text=note)
        expired = now >= self.expiry
        state = (self.url, expired, self.session)
        if state != self.rendered:
            self.rendered = state
            self.draw(expired)
        self.root.after(350, self.tick)

    def draw(self, expired):
        self.qr.delete("all")
        self.photo = None
        self.action.config(text="隐藏配对码", state="normal")
        self.caption.config(text="手机配对")
        if not self.session or expired or not self.url:
            text = "远程连接已关闭" if not self.session else ("打开手机上的随问\n点击「扫码配对」" if self.url else "正在建立加密连接…")
            self.qr.create_oval(22,22,220,220,fill=BG,outline="")
            self.qr.create_text(121,121,text=text,font=(FONT,12,"bold"),justify="center",fill=GREEN)
            self.help.config(text="首次使用，请先在手机上安装随问 APK。\n已配对的手机可直接发消息。")
            self.action.config(text="显示配对码",state="normal" if self.session and self.url else "disabled")
            return
        code = self.session.key.hex()
        value = "SW1|" + code + "|" + self.url
        self.help.config(text="手动配对码（请保密，2 分钟后隐藏）\n" + " ".join(code[i:i+4] for i in range(0,32,4)))
        qr = qrcode.QRCode(border=3, box_size=1)
        qr.add_data(value)
        qr.make(fit=True)
        qr.box_size = max(1, 242 // (qr.modules_count+6))
        self.photo = ImageTk.PhotoImage(qr.make_image().convert("RGB"))
        self.qr.create_image(121,121,image=self.photo)

    def stop(self):
        self.expiry = 0
        if self.session:
            self.session.close()
        self.session = None
        self.url = ""
        self.toggle.config(text="开启远程连接")
        self.status.config(text="已关闭")
        self.root.title("随问  ·  电脑端  ·  已关闭")

    def switch(self):
        if self.session:
            self.stop()
        else:
            self.start()

    def revoke(self):
        if messagebox.askyesno("撤销配对", "所有已配对手机都将失去访问权限。确定更换配对码吗？"):
            running = bool(self.session)
            self.stop()
            new_key()
            if running:
                self.start()
                self.perform()

    def close(self):
        self.stop()
        self.root.destroy()


if __name__ == "__main__":
    import ctypes
    ctypes.windll.user32.SetProcessDPIAware()
    mutex = ctypes.windll.kernel32.CreateMutexW(None, False, "Local\\SuiwenDesktop1")
    if ctypes.windll.kernel32.GetLastError() == 183:
        ctypes.windll.user32.MessageBoxW(0, "随问已经运行，请从任务栏打开。", "随问", 64)
        sys.exit(0)
    try:
        handler = RotatingFileHandler(LINK_LOG, maxBytes=128*1024, backupCount=1, encoding="utf-8")
        handler.setFormatter(logging.Formatter("%(asctime)s %(message)s"))
        log = logging.getLogger("suiwen.link")
        log.setLevel(logging.INFO)
        log.addHandler(handler)
    except OSError:
        pass  # Remote chat still works if the optional diagnostic log is unavailable.
    root = tk.Tk()
    try:
        Panel(root)
        root.mainloop()
    except Exception as error:
        messagebox.showerror("随问启动失败", str(error))
        raise
