"""
เมนูคลิกขวาที่ข้อความที่เลือก → บรรทัดที่ตั้งเองได้ (ค้นหาเว็บ / สร้างภาพใน Gemini / ฯลฯ)
ตั้งค่าที่ CardKit → ✏️ ทบทวน / แก้ไข → "แก้เมนูคลิกขวา…"

แต่ละบรรทัด: ชื่อ · ลิงก์ · prompt
  {text}   = ข้อความที่เลือก
  {prompt} = prompt ที่เติม {text} แล้ว (ใส่ในลิงก์ได้)
  copy     = คัดลอก prompt ไว้ด้วย (เว็บที่ส่งข้อความทางลิงก์ไม่ได้ → กด Cmd/Ctrl+V วาง)
"""

from urllib.parse import quote_plus

from aqt import gui_hooks, mw
from aqt.qt import (
    QAction, QApplication, QCheckBox, QDialog, QDialogButtonBox, QHBoxLayout, QHeaderView, QLabel,
    QPlainTextEdit, QPushButton, QTableWidget, QTableWidgetItem, QUrl, QVBoxLayout,
)
from aqt.utils import openLink, tooltip

from .mqa import ADDON, cfg, on

CFG = "context_actions"
DEFAULTS = [
    {"label": "🔍 ค้นหาในเว็บ", "url": "https://www.google.com/search?q={prompt}",
     "prompt": "{text}", "copy": False},
    {"label": "🎨 สร้างภาพ", "url": "https://gemini.google.com/app?prompt={prompt}",
     "prompt": "{text}\n\nสร้างภาพประกอบเรื่องข้างบนนี้ ให้จำง่าย เข้าใจทันทีที่เห็น", "copy": True},
]
_OLD_GEMINI_PROMPT = "สร้างภาพประกอบที่ช่วยให้จำเรื่องนี้ได้ง่าย เข้าใจทันทีที่เห็น: {text}"


def actions():
    v = cfg().get(CFG)
    if not isinstance(v, list):
        return [dict(d) for d in DEFAULTS]
    for a in v:                      # ของเก่า: Gemini ?q= ไม่ทำงาน → ?prompt= (ส่วนเสริม Send to Gemini อ่านได้)
        u = a.get("url") or ""
        if "gemini.google.com/app?q=" in u:
            a["url"] = u.replace("gemini.google.com/app?q=", "gemini.google.com/app?prompt=")
        if a.get("prompt") == _OLD_GEMINI_PROMPT:
            a["prompt"] = DEFAULTS[1]["prompt"]
    return v


def _short(text):
    t = " ".join(text.split())
    return t if len(t) <= 24 else t[:22] + "…"


def _run(a, text):
    prompt = (a.get("prompt") or "{text}").replace("{text}", text)
    if a.get("copy"):
        QApplication.clipboard().setText(prompt)
    url = (a.get("url") or "").replace("{prompt}", quote_plus(prompt)).replace("{text}", quote_plus(text))
    if url:
        openLink(QUrl(url))
    if a.get("copy"):
        tooltip("คัดลอก prompt แล้ว · ถ้า Gemini ไม่เติมให้ กด Cmd/Ctrl+V วาง "
                "(ติดตั้งส่วนเสริม Chrome \"Send to Gemini\" = เติมและส่งให้เอง)", period=3500)


def _add(menu, text):
    text = (text or "").strip()
    if not text or not on("web_search"):
        return
    if any(x.text().startswith("​") for x in menu.actions()):
        return                                       # กันขึ้นซ้ำ (เมนูเดียวกันถูกเรียก 2 hook)
    first = menu.actions()[0] if menu.actions() else None
    added = 0
    for a in actions():
        label = (a.get("label") or "").strip()
        if not label:
            continue
        act = QAction("​" + f"{label} “{_short(text)}”", menu)
        act.triggered.connect(lambda _=False, a=a, t=text: _run(a, t))
        if first is not None:
            menu.insertAction(first, act)
        else:
            menu.addAction(act)
        added += 1
    if added and first is not None:
        menu.insertSeparator(first)


def _on_webview_menu(webview, menu):
    try:
        _add(menu, webview.selectedText())
    except Exception:
        pass


def _on_editor_menu(editor_webview, menu):
    try:
        _add(menu, editor_webview.selectedText())
    except Exception:
        pass


# ---------------------------------------------------------------- หน้าแก้เมนู

def _clip_text():
    md = QApplication.clipboard().mimeData()
    if md is None:
        return ""
    if md.hasText():
        return md.text()
    if md.hasHtml():
        import re as _re
        import html as _h
        return _h.unescape(_re.sub(r"<[^>]+>", "", md.html()))
    return ""


class _PasteEdit(QPlainTextEdit):
    """กล่องข้อความที่ ⌘V / Ctrl+V วางได้แน่ ๆ (กันคีย์ลัดอื่นแย่ง)"""

    def event(self, ev):
        from aqt.qt import QEvent, QKeySequence
        if ev.type() == QEvent.Type.ShortcutOverride and ev.matches(QKeySequence.StandardKey.Paste):
            ev.accept()
            return True
        return super().event(ev)

    def keyPressEvent(self, ev):
        from aqt.qt import QKeySequence
        if ev.matches(QKeySequence.StandardKey.Paste):
            self.paste_clip()
            return
        super().keyPressEvent(ev)

    def paste_clip(self):
        t = _clip_text()
        if t:
            self.insertPlainText(t)
            self.setFocus()

class ActionsDialog(QDialog):
    COLS = ("ชื่อในเมนู", "ลิงก์ (ใส่ {prompt})", "prompt (ใส่ {text})", "คัดลอก")

    def __init__(self, parent=None):
        super().__init__(parent or mw)
        self.setWindowTitle("CardKit · เมนูคลิกขวา")
        self.resize(920, 560)
        lay = QVBoxLayout(self)
        tip = QLabel("{text} = ข้อความที่เลือก · {prompt} = prompt ที่เติมข้อความแล้ว · "
                     "ติ๊ก \"คัดลอก\" = คัดลอก prompt ไว้ให้วางเอง (เช่น Gemini) · "
                     "คลิกบรรทัดแล้วแก้ prompt ในกล่องด้านล่างได้หลายบรรทัด")
        tip.setWordWrap(True)
        tip.setStyleSheet("color: gray;")
        lay.addWidget(tip)
        self.t = QTableWidget(0, 4)
        self.t.setHorizontalHeaderLabels(self.COLS)
        h = self.t.horizontalHeader()
        h.setSectionResizeMode(0, QHeaderView.ResizeMode.ResizeToContents)
        h.setSectionResizeMode(1, QHeaderView.ResizeMode.Stretch)
        h.setSectionResizeMode(2, QHeaderView.ResizeMode.Stretch)
        h.setSectionResizeMode(3, QHeaderView.ResizeMode.ResizeToContents)
        lay.addWidget(self.t, 3)
        # กล่องแก้ prompt ของบรรทัดที่เลือก (หลายบรรทัดได้)
        head = QHBoxLayout()
        self.plabel = QLabel("prompt ของบรรทัดที่เลือก:")
        head.addWidget(self.plabel)
        head.addStretch(1)
        ins = QPushButton("แทรก {text}")
        ins.setToolTip("ใส่ตำแหน่งของข้อความที่คลุมดำ")
        ins.clicked.connect(lambda: self.pe.insertPlainText("{text}"))
        head.addWidget(ins)
        pst = QPushButton("📋 วาง")
        pst.setToolTip("วางข้อความจากคลิปบอร์ด (⌘V / Ctrl+V ก็ได้)")
        pst.clicked.connect(lambda: self.pe.paste_clip())
        head.addWidget(pst)
        lay.addLayout(head)
        self.pe = _PasteEdit()
        self.pe.setPlaceholderText("เช่น {text}\n\nสร้างภาพประกอบเรื่องข้างบนนี้ ให้จำง่าย")
        self.pe.textChanged.connect(self._pe_changed)
        lay.addWidget(self.pe, 2)
        self._loading = False
        self.t.currentCellChanged.connect(lambda r, c, pr, pc: self._load_pe(r))
        self.t.itemChanged.connect(self._item_changed)
        for a in actions():
            self._row(a)
        if self.t.rowCount():
            self.t.setCurrentCell(0, 2)
        row = QHBoxLayout()
        for txt, fn in (("＋ เพิ่มบรรทัด", self._add_row),
                        ("－ ลบบรรทัดที่เลือก", self._del),
                        ("↑", lambda: self._move(-1)), ("↓", lambda: self._move(1)),
                        ("คืนค่าเดิม", self._reset)):
            b = QPushButton(txt)
            b.clicked.connect(fn)
            row.addWidget(b)
        row.addStretch(1)
        bb = QDialogButtonBox(QDialogButtonBox.StandardButton.Ok | QDialogButtonBox.StandardButton.Cancel)
        bb.accepted.connect(self.accept)
        bb.rejected.connect(self.reject)
        row.addWidget(bb)
        lay.addLayout(row)

    def _row(self, a, at=None):
        r = self.t.rowCount() if at is None else at
        self.t.insertRow(r)
        for c, k in enumerate(("label", "url", "prompt")):
            self.t.setItem(r, c, QTableWidgetItem(a.get(k, "")))
        box = QCheckBox()
        box.setChecked(bool(a.get("copy")))
        self.t.setCellWidget(r, 3, box)

    def _load_pe(self, r):
        self._loading = True
        it = self.t.item(r, 2) if r >= 0 else None
        self.pe.setEnabled(it is not None)
        self.pe.setPlainText(it.text() if it else "")
        name = self.t.item(r, 0).text() if r >= 0 and self.t.item(r, 0) else ""
        self.plabel.setText(f"prompt ของ \"{name}\":" if name else "prompt ของบรรทัดที่เลือก:")
        self._loading = False

    def _pe_changed(self):
        if self._loading:
            return
        r = self.t.currentRow()
        if r < 0:
            return
        it = self.t.item(r, 2)
        if it is None:
            it = QTableWidgetItem("")
            self.t.setItem(r, 2, it)
        self._loading = True
        it.setText(self.pe.toPlainText())
        self._loading = False

    def _item_changed(self, it):
        # แก้ในตารางตรง ๆ → อัปเดตกล่องใหญ่ด้วย
        if not self._loading and it.column() in (0, 2) and it.row() == self.t.currentRow():
            self._load_pe(it.row())

    def _get(self, r):
        return {"label": (self.t.item(r, 0).text() if self.t.item(r, 0) else ""),
                "url": (self.t.item(r, 1).text() if self.t.item(r, 1) else ""),
                "prompt": (self.t.item(r, 2).text() if self.t.item(r, 2) else ""),
                "copy": self.t.cellWidget(r, 3).isChecked()}

    def _add_row(self):
        self._row({"label": "✨ ใหม่", "url": "", "prompt": "{text}"})
        self.t.setCurrentCell(self.t.rowCount() - 1, 0)

    def _del(self):
        r = self.t.currentRow()
        if r >= 0:
            self.t.removeRow(r)

    def _move(self, d):
        r = self.t.currentRow()
        n = r + d
        if r < 0 or n < 0 or n >= self.t.rowCount():
            return
        a = self._get(r)
        self.t.removeRow(r)
        self._row(a, n)
        self.t.setCurrentCell(n, 0)

    def _reset(self):
        self.t.setRowCount(0)
        for a in DEFAULTS:
            self._row(dict(a))

    def accept(self):
        c = cfg()
        c[CFG] = [self._get(r) for r in range(self.t.rowCount())]
        mw.addonManager.writeConfig(ADDON, c)
        super().accept()
        tooltip("บันทึกเมนูคลิกขวาแล้ว")


def open_dialog(parent=None):
    ActionsDialog(parent).exec()


gui_hooks.webview_will_show_context_menu.append(_on_webview_menu)
gui_hooks.editor_will_show_context_menu.append(_on_editor_menu)
