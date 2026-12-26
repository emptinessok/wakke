#!/usr/bin/env python3
"""Ищет элемент в дереве экрана от uiautomator.

find.py ui.xml "Готово"            центр элемента с таким текстом или описанием
find.py ui.xml "Часы:*"            то же по началу строки
find.py ui.xml "desc:Вибрация"     только по описанию
find.py ui.xml "id:button1"        по идентификатору в системных окнах
find.py ui.xml "class:CheckedTextView:2"  третий элемент такого класса

Третий аргумент: center (по умолчанию), text (сама строка), box (x0 y0 x1 y1)
или count (сколько таких на экране).
"""
import re
import sys
import xml.etree.ElementTree as ET


def plain(value):
    # В датах и отсчёте стоят неразрывные пробелы.
    return (value or "").replace("\u00a0", " ")


def matches(value, wanted):
    if wanted.endswith("*"):
        return bool(value) and value.startswith(wanted[:-1])
    return value == wanted


def candidates(root, wanted):
    nodes = root.iter("node")
    if wanted.startswith("class:"):
        _, name, number = wanted.split(":")
        found = [n for n in nodes if (n.get("class") or "").endswith(name)]
        if int(number) < len(found):
            node = found[int(number)]
            yield node, plain(node.get("text"))
    elif wanted.startswith("id:"):
        for node in nodes:
            if (node.get("resource-id") or "").endswith("/" + wanted[3:]):
                yield node, plain(node.get("text"))
    else:
        keys = ("text", "content-desc")
        if wanted.startswith("desc:"):
            keys, wanted = ("content-desc",), wanted[5:]
        for node in nodes:
            for key in keys:
                value = plain(node.get(key))
                if matches(value, plain(wanted)):
                    yield node, value


path, wanted = sys.argv[1], sys.argv[2]
mode = sys.argv[3] if len(sys.argv) > 3 else "center"
found = candidates(ET.parse(path).getroot(), wanted)
if mode == "count":
    print(sum(1 for _ in found))
    sys.exit()
for node, value in found:
    x0, y0, x1, y1 = map(int, re.findall(r"\d+", node.get("bounds")))
    if mode == "text":
        print(value)
    elif mode == "box":
        print(x0, y0, x1, y1)
    else:
        print((x0 + x1) // 2, (y0 + y1) // 2)
    break
