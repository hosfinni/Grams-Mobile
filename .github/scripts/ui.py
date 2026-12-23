#!/usr/bin/env python3
"""Find visible Android UI by text/content description instead of screen coordinates."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

mode, label = sys.argv[1:]
for attempt in range(10):
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/grams-ui.xml"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    xml = subprocess.check_output(["adb", "shell", "cat", "/sdcard/grams-ui.xml"], text=True)
    try:
        nodes = ET.fromstring(xml).iter("node")
        if mode == "absent":
            if any(label in (n.get("text"), n.get("content-desc")) for n in nodes):
                time.sleep(1)
                continue
            print(f"UI absent: {label}")
            sys.exit(0)
        for node in nodes:
            values = [node.get("text", ""), node.get("content-desc", "")]
            matches = any(label in v for v in values) if mode == "contains" else label in values
            if mode == "field":
                matches = node.get("class") == "android.widget.EditText"
            if matches:
                if mode in ("tap", "longpress", "field"):
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
                    point = [str((x1 + x2) // 2), str((y1 + y2) // 2)]
                    action = ["swipe", *point, *point, "850"] if mode == "longpress" else ["tap", *point]
                    subprocess.run(["adb", "shell", "input", *action], check=True)
                    if mode == "field":
                        time.sleep(0.5)
                        subprocess.run(["adb", "shell", "input", "text", label], check=True)
                print(f"UI {mode}: {label}")
                sys.exit(0)
    except ET.ParseError:
        pass
    time.sleep(1)
print(xml)
sys.exit(f"UI element not found: {label}")
