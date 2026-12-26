"""
หน้า Add: Alt+Enter (Mac = ⌥ Enter) = กด Add เหมือน Ctrl+Enter / ⌘ Enter
Mac: กด Control+Enter (ปุ่ม control จริง) ก็ Add ได้ด้วย กันกดสลับคีย์
"""

import sys

from aqt import gui_hooks
from aqt.qt import QKeySequence, QShortcut, Qt

from .mqa import on


def _add(addcards):
    try:
        addcards.add_current_note()
    except AttributeError:
        addcards.addCards()


def _init(addcards):
    if not on("add_alt_enter"):
        return
    keys = ["Alt+Return", "Alt+Enter"]
    if sys.platform == "darwin":
        keys += ["Meta+Return", "Meta+Enter"]       # Meta = ปุ่ม control จริงบน Mac
    for k in keys:
        sc = QShortcut(QKeySequence(k), addcards)
        sc.setContext(Qt.ShortcutContext.WindowShortcut)
        sc.activated.connect(lambda a=addcards: _add(a))


gui_hooks.add_cards_did_init.append(_init)
