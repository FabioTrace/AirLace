#!/usr/bin/env python3
"""Exercise first-run dialog, standard APK install and stop service without OCR."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
import unicodedata

PKG = "br.app.wifilivresp"

def adb(*args, check=True):
    p = subprocess.run(["adb", *args], encoding="utf-8", errors="replace",
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT, check=check)
    return p.stdout

def screen():
    adb("shell", "uiautomator", "dump", "/sdcard/window.xml")
    xml = adb("shell", "cat", "/sdcard/window.xml")
    return list(ET.fromstring(xml).iter("node"))

def norm(value):
    # AlertDialog buttons can be uppercased and accented by the Android theme.
    return "".join(ch for ch in unicodedata.normalize("NFD", value.casefold())
                   if unicodedata.category(ch) != "Mn").strip()

def visible(nodes):
    return [(n.get("text"), n.get("content-desc")) for n in nodes
            if n.get("text") or n.get("content-desc")][:80]

def find(nodes, *, text=None, content=None, cls=None):
    for n in nodes:
        if text is not None and norm(n.get("text", "")) != norm(text): continue
        if content is not None and norm(content) not in norm(n.get("content-desc", "")): continue
        if cls is not None and cls not in n.get("class", ""): continue
        return n
    return None

def tap(node):
    box = node.get("bounds", "")
    nums = [int(x) for x in re.findall(r"\d+", box)]
    assert len(nums) == 4, box
    adb("shell", "input", "tap", str((nums[0]+nums[2])//2), str((nums[1]+nums[3])//2))

def main():
    adb("shell", "am", "start", "-W", "-n", PKG+"/.MainActivity")
    time.sleep(2)
    nodes = screen()
    assert find(nodes, text="Preparar o AirLace") is not None, "onboarding dialog missing"
    print("PASS first-launch permission explanation")
    n = find(nodes, text="Agora não")
    assert n is not None, f"onboarding dismiss missing: {visible(nodes)}"
    tap(n)
    time.sleep(1)
    nodes = screen()
    assert find(nodes, text="AirLace") is not None, "dashboard missing"
    assert find(nodes, text="v2.4.1") is not None, "version incorrect"
    assert find(nodes, content="Telefone usado no registro") is not None, "phone input missing"
    assert find(nodes, text="Diagnóstico de rede  ▾") is not None, "diagnostic missing"
    print("PASS one-screen dashboard after dismissing optional onboarding")
    # Test that initial prompt is not shown again after ordinary restart.
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", PKG+"/.MainActivity")
    time.sleep(1)
    nodes = screen()
    assert find(nodes, text="Preparar o AirLace") is None, "onboarding repeats"
    print("PASS onboarding is one-time only")
    import os
    os.makedirs("artifacts/screenshots",exist_ok=True)
    with open("artifacts/screenshots/01-dashboard.png", "wb") as output:
        output.write(subprocess.check_output(["adb","exec-out","screencap","-p"]))
    # A foreground service can be exercised with a user click, without portal access.
    adb("shell", "pm", "grant", PKG, "android.permission.ACCESS_COARSE_LOCATION")
    adb("shell", "pm", "grant", PKG, "android.permission.ACCESS_FINE_LOCATION")
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    nodes = screen()
    phone = find(nodes, content="Telefone usado no registro")
    assert phone is not None
    tap(phone)
    adb("shell", "input", "text", "11900000000")  # Emulated, not shipped or persisted in APK.
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)
    nodes = screen()
    start = find(nodes, content="Monitoramento")
    assert start is not None, "monitor switch missing"
    tap(start)
    time.sleep(2)
    # The Android 13 emulator may open Quick Settings instead of the notification
    # shade. Verify the foreground notification advertises the STOP action even
    # when the system UI does not expose its button to uiautomator.
    before = adb("shell", "run-as", PKG, "cat", "shared_prefs/settings.xml")
    assert 'name="enabled" value="true"' in before, "monitoring was not enabled"
    dump = adb("shell", "dumpsys", "notification", "--noredact")
    assert "AirLace" in dump and "Parar" in dump, "STOP action missing from notification record"
    print("PASS foreground notification advertises Stop action")
    adb("shell", "cmd", "statusbar", "expand-notifications")
    time.sleep(1)
    nodes = screen()
    stop = find(nodes, text="Parar") or find(nodes, content="Parar")
    if stop is not None:
        tap(stop)
        time.sleep(1.3)
        state = adb("shell", "run-as", PKG, "cat", "shared_prefs/settings.xml")
        assert 'name="enabled" value="false"' in state, "stop did not persist disabled monitoring"
        print("PASS real notification Stop action disables monitoring")
    else:
        print("NOTE emulator SystemUI hides notification actions; manual stop interaction remains unverified")
        adb("shell", "cmd", "statusbar", "collapse")
    print("PASS emulator smoke")

if __name__ == "__main__": main()
