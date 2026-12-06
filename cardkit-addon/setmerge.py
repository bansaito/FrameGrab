"""
โจทย์แบบ "ข้อ 5 · ชุดที่ 6 ⏎ ข้อใดสะกดถูกต้องทุกคำ" → "ข้อ 5 ใดสะกดถูกต้องทุกคำ"
(ตัด "· ชุดที่ N" + รวมบรรทัด + ตัดคำว่า "ข้อ" ที่ซ้ำ) · เฉพาะรูปแบบนี้เท่านั้น การ์ดแบบอื่นไม่แตะ
ทำตอนออกจากช่องหน้า (เห็นผลทันที) และตอนกด Add
"""

import re

from aqt import gui_hooks

from .mqa import on

_SP = r"(?:\s|&nbsp;)*"
_PAT = re.compile(
    r"^(?P<lead>(?:\s|&nbsp;|<[^>]+>)*)"
    r"ข้อ" + _SP + r"(?P<n>\d+)" + _SP + r"(?:·|•|&middot;|&#183;)" + _SP + r"ชุดที่" + _SP + r"\d+" + _SP +
    r"(?:<br\s*/?>|</div>\s*<div[^>]*>|</p>\s*<p[^>]*>)" + _SP + r"(?P<open>(?:<(?!br)[a-z][^>]*>)*)" + _SP +
    r"ข้อ" + _SP, re.I)


def convert(front):
    """คืนด้านหน้าใหม่ หรือ None ถ้าไม่ตรงรูปแบบ"""
    m = _PAT.match(front or "")
    if not m:
        return None
    return f'{m.group("lead")}ข้อ {m.group("n")} {m.group("open")}' + front[m.end():]


def _apply(note):
    if not on("set_merge") or not note.fields:
        return False
    r = convert(note.fields[0])
    if r is None:
        return False
    note.fields[0] = r
    return True


def _on_unfocus(changed, note, idx):
    try:
        if idx == 0 and _apply(note):
            return True
    except Exception:
        pass
    return changed


def _on_add(problem, note):
    try:
        _apply(note)
    except Exception:
        pass
    return problem


gui_hooks.editor_did_unfocus_field.append(_on_unfocus)
gui_hooks.add_cards_will_add_note.append(_on_add)
