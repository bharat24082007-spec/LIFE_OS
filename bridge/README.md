# LifeOS Bridge

The V2.1 companion uses the same protocol as V2. Its packaged Windows executable is `bridge/dist/LifeOSBridge.exe`. Android displays the current pairing timestamp where available. Persistent connection history and restart-persistent pairing remain open.

Bridge connects LifeOS Android to a Windows PC on a trusted local network for files, links, clipboard text, device status, and optional Ollama chat.

## Install

Use the Windows x64 executable at `bridge/dist/LifeOSBridge.exe` if supplied with your build. This development executable is unsigned. The source runs with Python and Tk.

```powershell
python -m venv bridge/.venv
& bridge/.venv/Scripts/python.exe -m pip install -r bridge/requirements.txt
& bridge/.venv/Scripts/python.exe bridge/desktop.py
```

## Pair

1. Connect both devices to the same private network and open Bridge on Windows.
2. Choose a receive folder, enter the PC's private IPv4 address and port, and select **Start**. If Windows Firewall prompts, allow access only on the intended private network.
3. Select **Pair**. Windows copies a one-use payload containing its address, certificate fingerprint and random pairing code. Move it to your Android device through a trusted channel and paste it into **Settings → Windows Bridge** within three minutes.
4. Use **Refresh** on Android to view incoming transfers, then save, copy, or review the item. Both sides only read clipboard text when the user presses the send control. Files are capped at 25 MiB each.
5. Select **Revoke** on Windows to invalidate access. **Forget device** removes the pairing from Android. The Windows service holds one active device and requires re-pairing after it stops. Keep Bridge off on networks you do not trust.

## Ollama

Start your own Ollama installation listening on Windows loopback. In Bridge, enable **Allow paired Android to use local Ollama**. In Android, choose **Paired Ollama** under AI settings and use **Test saved connection** to list models. Select a model and save. Queries use the existing one-request approval screen. Bridge does not install or download models.

## Test and build

```powershell
python -m unittest discover -s bridge -v
python bridge/verify_android.py emulator-5556
python -m pip install pyinstaller==6.22.3
python -m PyInstaller --noconfirm --onefile --windowed --name LifeOSBridge --distpath bridge/dist --workpath bridge/build --specpath bridge bridge/desktop.py
```

The Android integration script expects the app and instrumentation APKs to be installed on a dedicated emulator. It starts a loopback TLS fixture and removes its ADB reverse mapping on exit. The Python 3.15 Windows build may require adding the Tcl/Tk zip archives from the Python installation using PyInstaller `--add-data`. If its cryptography wheel requires an absent free-threaded Python DLL, use the matching Windows x64 stable-ABI wheel for the same package version.
