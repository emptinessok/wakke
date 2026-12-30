#!/usr/bin/env python3
"""Временно: где на экране клавиши. keys.py окна.xml "g" или "key_pos_ime_action|done"; без второго печатает все."""
import re
import sys
import xml.etree.ElementTree as ET

keys = {}
for node in ET.parse(sys.argv[1]).getroot().iter("node"):
    box = [int(x) for x in re.findall(r"\d+", node.get("bounds") or "")]
    if "inputmethod" not in (node.get("package") or "") or len(box) != 4:
        continue
    at = f"{(box[0] + box[2]) // 2} {(box[1] + box[3]) // 2}"
    for name in (node.get("content-desc"), node.get("text"), (node.get("resource-id") or "").split("/")[-1]):
        if name:
            keys.setdefault(name.lower(), at)
if len(sys.argv) < 3:
    print("; ".join(f"{name} {at}" for name, at in keys.items()))
else:
    print(next((keys[name] for name in sys.argv[2].split("|") if name in keys), ""))
