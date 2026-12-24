"""Emulator test: build 1 of the app updates itself to the latest GitHub release and keeps its data.
Usage: update-test.py ask|silent"""
import json, os, re, subprocess, sys, time, urllib.request
import websocket      # pip: websocket-client
PKG, MODE = "com.cretaobd.app", sys.argv[1]
APK = "android/app/build/outputs/apk/debug/app-debug.apk"
os.makedirs("shots", exist_ok=True)

def adb(*a, check=True):
    r = subprocess.run(["adb", *a], capture_output=True, text=True, errors="replace", timeout=120)
    if check and r.returncode: raise SystemExit(f"adb {a}: {r.stdout}{r.stderr}")
    return r.stdout
def shot(n):
    with open(f"shots/{n}.png", "wb") as f: f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def version(): return int(re.search(r"versionCode=(\d+)", adb("shell", "dumpsys", "package", PKG)).group(1))
def find(*texts):
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
    ui = adb("shell", "cat", "/sdcard/ui.xml", check=False)
    for t in texts:
        for n in re.findall(r"<node [^>]*>", ui):
            if re.search(rf'(text|content-desc)="{t}"', n, re.I):
                x0, y0, x1, y1 = map(int, re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', n).groups())
                if x1 > x0 and y1 > y0: return t, (x0 + x1) // 2, (y0 + y1) // 2
def tap(*texts, secs=60):
    end = time.time() + secs
    while time.time() < end:
        f = find(*texts)
        if f: print("tap", f, flush=True); adb("shell", "input", "tap", str(f[1]), str(f[2])); return f[0]
        time.sleep(1)
    shot("not-found"); print(adb("shell", "cat", "/sdcard/ui.xml", check=False)[:6000])
    raise SystemExit(f"never saw {texts}")

adb("install", *(["-i", PKG] if MODE == "silent" else []), APK)
adb("shell", "appops", "set", PKG, "REQUEST_INSTALL_PACKAGES", "allow")
old = version(); print("installed build", old)
adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
time.sleep(6)
adb("shell", "run-as", PKG, "sh", "-c", "'mkdir -p files && echo kept > files/marker'")

def js(code):
    """Run code in the app's page through the WebView debugging port (open because this is a debug build)."""
    pid = adb("shell", "pidof", PKG).strip()
    adb("forward", "tcp:9222", f"localabstract:webview_devtools_remote_{pid}")
    url = json.load(urllib.request.urlopen("http://127.0.0.1:9222/json", timeout=10))[0]["webSocketDebuggerUrl"]
    ws = websocket.create_connection(url, timeout=15, suppress_origin=True)
    ws.send(json.dumps({"id": 1, "method": "Runtime.evaluate", "params": {"expression": code, "userGesture": True, "returnByValue": True}}))
    while True:
        m = json.loads(ws.recv())
        if m.get("id") == 1: ws.close(); return m["result"]["result"].get("value")

js("localStorage.setItem('testTrip', 'kept')")
time.sleep(2)
js("document.querySelector('#updBtn').click()")
end = time.time() + 90
while time.time() < end:
    s = json.loads(js("AndroidBT.updateState()")); print(s, flush=True)
    if s["state"] == "ready": break
    if s["state"] in ("available", "idle", "error"): js("document.querySelector('[data-upd]').click()")
    time.sleep(3)
else: shot("not-ready"); raise SystemExit("the update never became ready")
time.sleep(1); shot("1-update-screen")
if s["silent"] != (MODE == "silent"): raise SystemExit("wrong starting point for this test")
if MODE == "ask":
    js("document.querySelector('[data-upd=install]').click()")
    time.sleep(6); shot("2-android-asks")
    tap("Update", "Install", secs=30)
else:
    time.sleep(5)
    if version() != old: raise SystemExit("installed while the app was still open")
    adb("shell", "input", "keyevent", "HOME")
end = time.time() + 90
while version() == old and time.time() < end: time.sleep(2)
new = version(); shot("3-after")
print("now build", new, "| marker:", adb("shell", "run-as", PKG, "cat", "files/marker", check=False).strip())
print(adb("logcat", "-d", "-s", "CretaOBD:*", check=False)[-1500:])
if new <= old: raise SystemExit("not updated")
if "kept" not in adb("shell", "run-as", PKG, "cat", "files/marker"): raise SystemExit("data was lost")
adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(8); shot("4-new-version")
if js("localStorage.getItem('testTrip')") != "kept": raise SystemExit("the page's data was lost")
print("OK", MODE)
