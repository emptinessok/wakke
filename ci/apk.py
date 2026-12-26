#!/usr/bin/env python3
"""Что готовый APK просит у телефона и что в нём открыто другим приложениям.

apkanalyzer manifest print X.apk | python3 ci/apk.py

Ответ сверяется с ci/apk.txt: библиотека или правка не добавит лишнее незаметно.
"""
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"

lines = []
for node in ET.parse(sys.stdin.buffer).iter():
    name = node.get(ANDROID + "name")
    if node.tag.startswith("uses-permission"):
        lines.append(f"разрешение {name}")
    if node.get(ANDROID + "exported") == "true":
        guard = node.get(ANDROID + "permission")
        lines.append(f"открыто {node.tag} {name}" + (f", только с {guard}" if guard else ""))
    if node.get(ANDROID + "debuggable") == "true":
        lines.append("отладочная сборка")
print("\n".join(sorted(lines)))
