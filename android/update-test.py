"""Emulator test: build 1 of the app updates itself to the latest GitHub release and keeps its data.
Usage: update-test.py ask|silent"""
import os, re, subprocess, sys, time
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
tap("More"); tap("App update")
end = time.time() + 90
while not find("Install update") and time.time() < end:
    if find("Download", "Check for updates"): tap("Download", "Check for updates", secs=5)
    time.sleep(2)
shot("1-update-screen")
if MODE == "ask":
    tap("Install update")
    time.sleep(8)
    shot("2-android-asks"); tap("Update", "Install", secs=30)
else:
    end = time.time() + 60
    while "update.apk" not in adb("shell", "run-as", PKG, "ls", "cache", check=False) and time.time() < end: time.sleep(2)
    adb("shell", "input", "keyevent", "HOME")
end = time.time() + 90
while version() == old and time.time() < end: time.sleep(2)
new = version(); shot("3-after")
print("now build", new, "| marker:", adb("shell", "run-as", PKG, "cat", "files/marker", check=False).strip())
print(adb("logcat", "-d", "-s", "CretaOBD:*", check=False)[-1500:])
if new <= old: raise SystemExit("not updated")
if "kept" not in adb("shell", "run-as", PKG, "cat", "files/marker"): raise SystemExit("data was lost")
adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(6); shot("4-new-version")
print("OK", MODE)
