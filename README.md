# OllamaPocket

Chat with the Ollama models on your Windows PC from an Android phone over Wi-Fi or mobile data. Your PC runs inference. The phone streams replies, renders Markdown, tables and math, and keeps your conversation history.

[Download the Android APK](https://github.com/sunfeiyu666/OllamaPocket/releases/latest) · [Get the Windows companion and source](https://github.com/sunfeiyu666/OllamaPocket/archive/refs/heads/main.zip)

**Interface language** · The Android app and Windows companion currently use Simplified Chinese. The installed app is named **随问** (Suiwen).

## What you can do

- Pair once with a QR code, then reconnect from another network.
- Switch between locally installed models and toggle thinking on supported models.
- Read streaming replies, expand reasoning when available, and resume interrupted requests while the PC still holds the session.
- Search conversation history and copy formatted answers. Optional character profiles have separate histories.

## First run

### 1. Prepare your Windows PC

Install [Ollama](https://ollama.com/download/windows), Python 3.13 with Tkinter, and the Windows OpenSSH Client. Start Ollama and check your local models in PowerShell.

```powershell
ollama list
```

If the list is empty, download a model that fits your PC. For example, run `ollama pull qwen3:4b`. The companion expects Ollama at `127.0.0.1:11434`. Leave it bound to localhost.

### 2. Start the companion

Extract the source ZIP or clone this repository. Open PowerShell in the folder containing `Start-OllamaPocket.cmd` and run the following commands once.

```powershell
py -3.13 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r desktop\requirements.txt
```

Double-click **Start-OllamaPocket.cmd**. Select **开启远程连接** (Enable remote connection) and wait for **已连接** (Connected).

### 3. Pair your phone

1. Install the APK from [Releases](https://github.com/sunfeiyu666/OllamaPocket/releases/latest) on Android 8.0 or newer.
2. Select **显示配对码** (Show pairing code) on the PC.
3. Open **随问** on the phone and select **扫码配对** (Scan to pair). You can also enter the 32-character code manually.
4. Choose a model at the top of the chat screen and send a message.

**Next time**, start Ollama, launch the companion and enable the remote connection. Keep the PC awake and online. You can minimize the window. Open the Android app to reconnect with the saved pairing.

## Connection and privacy

```text
Android app  <-- HTTPS via localhost.run -->  Windows companion  -->  Ollama on localhost
     |                                              |
     +------ encrypted address update via ntfy.sh --+
```

The companion opens an outbound SSH tunnel to localhost.run. It publishes an encrypted tunnel address through ntfy.sh so the phone can find the PC when the address changes. Chat payloads use AES-GCM with keys derived from the shared pairing secret. These third-party services can observe connection metadata. Their availability and your network's outbound SSH policy affect connectivity.

Treat the QR code and manual code as credentials. The panel hides them after two minutes, but the pairing secret stays valid. If a code is shared or a phone is lost, select **撤销配对** (Revoke pairing) on the PC, then pair your devices again. Revocation affects all paired phones.

The companion protects the pairing secret with Windows DPAPI. The Android app encrypts saved conversations and pairing settings using a key in Android Keystore.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| No models appear | Run `ollama list` on the PC and confirm that at least one model is installed locally. Cloud-only models are filtered out. |
| Connection times out | Keep the PC awake. Check that the companion is connected, OpenSSH Client is installed, and the network allows outbound SSH and HTTPS. |
| The PC address changed | Wait for address sync. If needed, display a fresh QR code and scan it on the paired phone. |
| The companion closes at startup | Run `.\.venv\Scripts\python.exe desktop\panel.pyw` from PowerShell to see the error. Connection logs are in `%LOCALAPPDATA%\Suiwen\connection.log`. |

## Build and test

Open the **android** directory in Android Studio. The project uses Android SDK 37 and a Gradle daemon configured for JDK 25. The debug variant has a separate application ID so it can coexist with the release app.

```powershell
Set-Location android
.\gradlew.bat :app:assembleDebug
Set-Location ..
```

The debug APK is in `android/app/build/outputs/apk/debug/`. Run the companion's local regression tests from the repository root.

```powershell
.\.venv\Scripts\python.exe -m unittest discover -s desktop -p "test_*.py"
```

The Android logic checks are in `android/checks/`. Release signing keys, pairing data and local build outputs are excluded from the repository.
