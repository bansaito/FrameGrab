"""
เมนูคลิกขวาที่ข้อความที่เลือก → บรรทัดที่ตั้งเองได้ (ค้นหาเว็บ / สร้างภาพใน Gemini / ฯลฯ)
ตั้งค่าที่ CardKit → ✏️ ทบทวน / แก้ไข → "แก้เมนูคลิกขวา…"

แต่ละบรรทัด: ชื่อ · ลิงก์ · prompt
  prompt   = ข้อความที่ต่อท้าย "ข้อความที่คลุมดำ" ให้เอง (ว่าง = ใช้แค่ข้อความที่คลุมดำ)
  ลิงก์    = วางลิงก์ธรรมดา (Google / Gemini หน้าไหนก็ได้) ระบบเติมข้อความให้เองเบื้องหลัง
             เว็บอื่น: ใส่ {prompt} ตรงที่อยากให้ข้อความไปอยู่ (ไม่ใส่ = เปิดลิงก์เฉย ๆ)
  ({text} ใน prompt ยังใช้ได้ ถ้าอยากวางข้อความที่คลุมดำไว้ตรงอื่น)
  copy     = คัดลอก prompt ไว้ด้วย (เว็บที่ส่งข้อความทางลิงก์ไม่ได้ → กด Cmd/Ctrl+V วาง)
"""

from urllib.parse import quote_plus

from aqt import gui_hooks, mw
from aqt.qt import (
    QAction, QApplication, QCheckBox, QDialog, QDialogButtonBox, QHBoxLayout, QHeaderView, QLabel,
    QComboBox, QObject, QPlainTextEdit, QPushButton, QTableWidget, QTableWidgetItem, QUrl, QVBoxLayout,
)
from aqt.utils import openLink, tooltip

from .mqa import ADDON, cfg, on

CFG = "context_actions"
DEFAULTS = [
    {"label": "🔍 ค้นหาในเว็บ", "url": "https://www.google.com/search",
     "prefix": "", "prompt": "", "copy": False},
    {"label": "🎨 สร้างภาพ", "url": "https://gemini.google.com/app", "prefix": "สร้างภาพ",
     "prompt": "สร้างภาพประกอบเรื่องข้างบนนี้ ให้จำง่าย เข้าใจทันทีที่เห็น", "copy": True},
]
MODES = (("", "ไม่เปลี่ยน"), ("auto", "อัตโนมัติ"), ("general", "เร็ว / ทั่วไป"), ("deep", "ให้เหตุผล / เจาะลึก"),
         ("code", "Pro / โค้ด"))
THINKS = (("", "ไม่เปลี่ยน"), ("low", "ต่ำ"), ("mid", "ปานกลาง"), ("high", "สูง"), ("max", "สูงสุด"))
_COPY_ROW = {"label": "📋 คัดลอก", "url": "",
             "prompt": "สร้างภาพประกอบเรื่องข้างบนนี้ ให้จำง่าย เข้าใจทันทีที่เห็น", "copy": True}
_COPY_ADDED = "context_actions_copy_added"
DEFAULT_PREFIX = "สร้างภาพ"                 # คำนำหน้าข้อความ (ค่าเริ่มต้น · ลบทิ้งได้)
_OLD_GEMINI_PROMPT = "สร้างภาพประกอบที่ช่วยให้จำเรื่องนี้ได้ง่าย เข้าใจทันทีที่เห็น: {text}"


def actions():
    c = cfg()
    v = c.get(CFG)
    if not isinstance(v, list):
        return [dict(d) for d in DEFAULTS]
    if c.get(_COPY_ADDED):           # รุ่นก่อนเพิ่มบรรทัด 📋 คัดลอก ให้เอง (เข้าใจผิด) → เอาออก ถ้ายังไม่ได้แก้
        v = [a for a in v if a != _COPY_ROW]
        c[CFG] = v
        c.pop(_COPY_ADDED, None)
        try:
            mw.addonManager.writeConfig(ADDON, c)
        except Exception:
            pass
    for a in v:                      # ของเก่า: Gemini ?q= ไม่ทำงาน → ?prompt= (ส่วนเสริม Send to Gemini อ่านได้)
        u = a.get("url") or ""
        if "gemini.google.com/app?q=" in u:
            a["url"] = u.replace("gemini.google.com/app?q=", "gemini.google.com/app?prompt=")
        pr = a.get("prompt") or ""
        if pr == _OLD_GEMINI_PROMPT:
            pr = DEFAULTS[1]["prompt"]
        # ของเก่ามี {text} นำหน้า → ตอนนี้ต่อท้ายให้เองแล้ว ตัดออก
        if pr.strip() == "{text}":
            pr = ""
        elif pr.startswith("{text}"):
            pr = pr[len("{text}"):].lstrip("\n :")
        a["prompt"] = pr
        a["url"] = clean_url(a.get("url") or "")
        if "prefix" not in a:        # ยังไม่เคยมีช่องคำนำหน้า → บรรทัดสร้างภาพได้ "สร้างภาพ" (ลบเองได้)
            a["prefix"] = DEFAULT_PREFIX if "สร้างภาพ" in (a.get("label") or "") else ""
    return v


def _known(url):
    """("prompt"|"q"|None) · เว็บที่รู้จัก เติมข้อความให้เองได้"""
    from urllib.parse import urlsplit
    try:
        sp = urlsplit(url.strip())
    except ValueError:
        return None
    host = (sp.hostname or "").lower()
    if host == "gemini.google.com":
        return "prompt"
    if (host.startswith("www.google.") or host.startswith("google.")) and sp.path.rstrip("/") == "/search":
        return "q"
    return None


def clean_url(url):
    """ตัด ?prompt={prompt} / ?q={prompt} ออกจากลิงก์ที่รู้จัก (เติมให้เองเบื้องหลัง)"""
    from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit
    k = _known(url)
    if not k or "{" not in url:
        return url
    sp = urlsplit(url.strip())
    q = [(a, b) for a, b in parse_qsl(sp.query, keep_blank_values=True) if b not in ("{prompt}", "{text}")]
    return urlunsplit((sp.scheme, sp.netloc, sp.path, urlencode(q), sp.fragment))


def build_url(url, prompt, text, a=None):
    from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit
    url = (url or "").strip()
    if not url:
        return ""
    if "{prompt}" in url or "{text}" in url:
        return url.replace("{prompt}", quote_plus(prompt)).replace("{text}", quote_plus(text))
    k = _known(url)
    if not k:
        return url
    sp = urlsplit(url)
    q = [(x, y) for x, y in parse_qsl(sp.query, keep_blank_values=True) if x != k] + [(k, prompt)]
    if k == "prompt" and a:                       # Gemini: โหมด / ระดับการคิด (ส่วนเสริมเลือกให้)
        if a.get("mode"):
            q.append(("ckmode", a["mode"]))
        if a.get("think"):
            q.append(("ckthink", a["think"]))
    if k == "prompt":
        # Gemini: ใส่ทั้งหมดไว้หลัง # เสมอ
        #  · ส่วนเสริมอื่น (เช่น Superpower) อ่าน ?prompt= แล้วกดส่งเองก่อน → ของเราไปเปลี่ยนโมเดลทับ = คำตอบถูกหยุด
        #  · prompt ยาว ไม่โดน Google ตอบ Error 400
        ck = [(x, y) for x, y in q if x in ("prompt", "ckmode", "ckthink")]
        q = [(x, y) for x, y in q if x not in ("prompt", "ckmode", "ckthink")]
        frag = urlencode([("ckprompt" if x == "prompt" else x, y) for x, y in ck])
        return urlunsplit((sp.scheme, sp.netloc, sp.path, urlencode(q), frag))
    return urlunsplit((sp.scheme, sp.netloc, sp.path, urlencode(q), sp.fragment))


LONG_URL = 3000          # เกินนี้ย้าย prompt ไปไว้หลัง # (Google รับลิงก์ยาวได้จำกัด)


def _short(text):
    t = " ".join(text.split())
    return t if len(t) <= 24 else t[:22] + "…"


def build_prompt(a, text):
    """คำนำหน้า + ข้อความที่คลุมดำ + prompt ต่อท้าย (ถ้า prompt มี {text} = วางตรงนั้นแทน)"""
    pre = (a.get("prefix") or "").strip()
    if pre:
        text = f"{pre} {text}"
    pr = (a.get("prompt") or "").strip()
    if "{text}" in pr:
        return pr.replace("{text}", text)
    return f"{text}\n\n{pr}" if pr else text


def _run(a, text):
    prompt = build_prompt(a, text)
    if a.get("copy"):
        QApplication.clipboard().setText(prompt)
    url = build_url(a.get("url"), prompt, text, a)
    if url and "#ckprompt=" in url and len(url) > LONG_URL and not a.get("copy"):
        QApplication.clipboard().setText(prompt)     # กันพลาด: ส่วนเสริมรุ่นเก่ายังอ่าน # ไม่เป็น → วางเองได้
    if url:
        openLink(QUrl(url))
    elif not a.get("copy"):
        QApplication.clipboard().setText(prompt)     # ไม่มีลิงก์ = คัดลอกอย่างเดียว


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


def _cmd_key(ev):
    """⌘/Ctrl + V C X A Z ตามตำแหน่งปุ่ม (แป้นไทยก็ได้) · ไม่ใช่ = None"""
    from aqt.qt import QKeySequence, Qt
    if ev.matches(QKeySequence.StandardKey.Paste):
        return "V"
    mods = ev.modifiers()
    if not (mods & Qt.KeyboardModifier.ControlModifier) or (mods & Qt.KeyboardModifier.AltModifier):
        return None
    try:
        from . import keymap
        k = keymap.latin(ev)
    except Exception:
        k = None
    if not k:
        t = ev.text() or ""
        k = t.upper() if len(t) == 1 and t.isascii() else None
    return k if k in ("V", "C", "X", "A", "Z") else None


class _TablePaste(QObject):
    """วางตอนเลือกช่องในตาราง (เช่นวางจาก Maccy ที่ทำให้ช่องหลุดโหมดแก้ไข)
    ช่อง prompt → ลงกล่อง prompt ด้านล่าง · ช่องอื่น → แทนที่ข้อความในช่อง"""

    def __init__(self, dlg):
        super().__init__(dlg)
        self.dlg = dlg

    def eventFilter(self, obj, ev):
        from aqt.qt import QEvent, QAbstractItemView
        t = ev.type()
        if t not in (QEvent.Type.ShortcutOverride, QEvent.Type.KeyPress):
            return False
        if self.dlg.t.state() == QAbstractItemView.State.EditingState:
            return False                         # กำลังแก้ในช่องอยู่ → ให้ช่องจัดการเอง
        from aqt.qt import Qt
        if on("row_bksp") and not ev.modifiers() & ~Qt.KeyboardModifier.KeypadModifier \
                and ev.key() in (Qt.Key.Key_Backspace, Qt.Key.Key_Delete):
            # เลือกแถว (เช่นคลิกเลขบรรทัด) แล้วกด ⌫ / Delete = ลบแถวนั้นทันที
            if t == QEvent.Type.ShortcutOverride:
                ev.accept()
                return True
            self.dlg._del_at(self.dlg.t.currentRow())
            return True
        k = _cmd_key(ev)
        if k == "Z" and getattr(self.dlg, "_trash", None):
            if t == QEvent.Type.ShortcutOverride:
                ev.accept()
                return True
            self.dlg._undo_del()                 # ⌘Z / Ctrl+Z = เอาแถวที่ลบคืน
            return True
        if k not in ("V", "C"):
            return False
        if t == QEvent.Type.ShortcutOverride:
            ev.accept()
            return True
        r, c = self.dlg.t.currentRow(), self.dlg.t.currentColumn()
        if r < 0 or c < 0 or c > 3:
            return True
        if k == "C":
            it = self.dlg.t.item(r, c)
            QApplication.clipboard().setText(it.text() if it else "")
            return True
        txt = _clip_text()
        if not txt:
            return True
        if c == 3:
            self.dlg.pe.setFocus()
            self.dlg.pe.moveCursor(self.dlg.pe.textCursor().MoveOperation.End)
            self.dlg.pe.insertPlainText(txt)
        else:
            it = self.dlg.t.item(r, c)
            if it is None:
                it = QTableWidgetItem("")
                self.dlg.t.setItem(r, c, it)
            it.setText(txt.strip())
        return True


class _PasteEdit(QPlainTextEdit):
    """กล่องข้อความที่ ⌘V / Ctrl+V (และ ⌘C ⌘X ⌘A ⌘Z) ใช้ได้แน่ ๆ แม้แป้นเป็นภาษาไทย
    (Maccy / ตัวจัดการคลิปบอร์ดอื่นวางด้วยการส่ง ⌘V → ตอนแป้นไทยปุ่มนี้คือ "อ")"""

    def _cmd(self, ev):
        return _cmd_key(ev)

    def event(self, ev):
        from aqt.qt import QEvent
        if ev.type() == QEvent.Type.ShortcutOverride and self._cmd(ev):
            ev.accept()                         # กันคีย์ลัดอื่นแย่ง
            return True
        return super().event(ev)

    def keyPressEvent(self, ev):
        from aqt.qt import Qt
        k = self._cmd(ev)
        if k == "V":
            self.paste_clip()
        elif k == "C":
            self.copy()
        elif k == "X":
            self.cut()
        elif k == "A":
            self.selectAll()
        elif k == "Z":
            self.redo() if ev.modifiers() & Qt.KeyboardModifier.ShiftModifier else self.undo()
        else:
            super().keyPressEvent(ev)

    def paste_clip(self):
        t = _clip_text()
        if t:
            self.insertPlainText(t)
            self.setFocus()

class ActionsDialog(QDialog):
    COLS = ("ชื่อในเมนู", "ลิงก์", "คำนำหน้า", "prompt (ต่อท้ายข้อความที่คลุมดำ)", "คัดลอก", "โหมด Gemini", "การคิด")

    def __init__(self, parent=None):
        super().__init__(parent or mw)
        self.setWindowTitle("CardKit · เมนูคลิกขวา")
        self.resize(1100, 560)
        lay = QVBoxLayout(self)
        tip = QLabel("ส่งไป = คำนำหน้า + ข้อความที่คลุมดำ + prompt · คำนำหน้า/prompt ว่างได้ · "
                     "ลิงก์ Google / Gemini (หน้าไหนก็ได้) วางธรรมดา ระบบส่งข้อความให้เอง · "
                     "ติ๊ก \"คัดลอก\" = คัดลอก prompt ไว้ให้วางเอง · ลิงก์ว่าง = คัดลอกอย่างเดียว ไม่เปิดเว็บ · "
                     "คลิกบรรทัดแล้วแก้ prompt ในกล่องด้านล่างได้หลายบรรทัด")
        tip.setWordWrap(True)
        tip.setStyleSheet("color: gray;")
        lay.addWidget(tip)
        # สวิตช์ของหน้านี้ (เดิมอยู่ในเมนู CardKit) · มีผลกับการลาก/ลบ เมื่อเปิดหน้านี้ครั้งถัดไป
        from .mqa import KEYS, DEFAULT_ON, cfg as _c
        sw = QHBoxLayout()
        for key, txt in (("web_search", "เปิดเมนูคลิกขวา"), ("row_drag", "ลากเลขบรรทัดเพื่อย้าย"),
                         ("row_menu", "คลิกขวาที่แถว = ลบ"), ("row_bksp", "⌫ = ลบแถว"),
                         ("shared_prompt", "คลุมดำประโยคซ้ำ = แก้ทุกแถว")):
            b = QCheckBox(txt)
            b.setChecked(bool(_c().get(KEYS[key], key in DEFAULT_ON)))
            b.setStyleSheet("color: gray;")

            def flip(v, k=key):
                c = _c()
                c[KEYS[k]] = bool(v)
                mw.addonManager.writeConfig(ADDON, c)
            b.toggled.connect(flip)
            sw.addWidget(b)
        sw.addStretch(1)
        lay.addLayout(sw)
        self.t = QTableWidget(0, 7)
        self.t.setHorizontalHeaderLabels(self.COLS)
        h = self.t.horizontalHeader()
        h.setSectionResizeMode(0, QHeaderView.ResizeMode.ResizeToContents)
        h.setSectionResizeMode(1, QHeaderView.ResizeMode.Stretch)
        h.setSectionResizeMode(2, QHeaderView.ResizeMode.ResizeToContents)
        h.setSectionResizeMode(3, QHeaderView.ResizeMode.Stretch)
        for col in (4, 5, 6):
            h.setSectionResizeMode(col, QHeaderView.ResizeMode.ResizeToContents)
        lay.addWidget(self.t, 3)
        # กล่องแก้ prompt ของบรรทัดที่เลือก (หลายบรรทัดได้)
        head = QHBoxLayout()
        self.plabel = QLabel("prompt ของบรรทัดที่เลือก:")
        head.addWidget(self.plabel)
        # ส่วนที่ใช้ร่วมกันหลายแถว (ขึ้นเฉพาะตอนคลุมดำ)
        self.share_lbl = QLabel("")
        self.share_lbl.setStyleSheet("color:#C4B5FD; background:rgba(139,92,246,0.18);"
                                     " border-radius:4px; padding:1px 6px; font-size:11px;")
        self.share_lbl.hide()
        head.addWidget(self.share_lbl)
        self.share_solo = QPushButton("แก้แถวนี้แถวเดียว")
        self.share_solo.setCheckable(True)
        self.share_solo.setFlat(True)
        self.share_solo.setStyleSheet("font-size:11px; color:gray;")
        self.share_solo.toggled.connect(lambda v: self._paint_share())
        self.share_solo.hide()
        head.addWidget(self.share_solo)
        self.share_x = QPushButton("✕")                  # ปิดโหมดแก้คำซ้ำ (จาง ๆ)
        self.share_x.setFlat(True)
        self.share_x.setFixedWidth(22)
        self.share_x.setToolTip("ปิดโหมดแก้คำซ้ำ · แก้แค่แถวนี้ต่อ (Esc ก็ได้)")
        self.share_x.setStyleSheet("QPushButton{color:rgba(156,163,175,0.45); font-size:12px; border:none;"
                                   " background:transparent;} QPushButton:hover{color:#E5E7EB;}")
        self.share_x.clicked.connect(self._share_off)
        self.share_x.hide()
        head.addWidget(self.share_x)
        self._sh = None
        head.addStretch(1)
        pst = QPushButton("📋 วาง")
        pst.setToolTip("วางข้อความจากคลิปบอร์ด (⌘V / Ctrl+V ก็ได้)")
        pst.clicked.connect(lambda: self.pe.paste_clip())
        head.addWidget(pst)
        lay.addLayout(head)
        self.pe = _PasteEdit()
        self.pe.setPlaceholderText("เช่น สร้างภาพประกอบเรื่องข้างบนนี้ ให้จำง่าย\n(จะต่อท้ายข้อความที่คลุมดำให้เอง)")
        self.pe.textChanged.connect(self._pe_changed)
        self.pe.selectionChanged.connect(self._sel_changed)
        from aqt.qt import QShortcut, QKeySequence, Qt as _Qt
        _esc = QShortcut(QKeySequence("Escape"), self.pe)
        _esc.setContext(_Qt.ShortcutContext.WidgetShortcut)
        _esc.activated.connect(lambda: self._share_off() if self._sh else self.close())
        lay.addWidget(self.pe, 2)
        self._loading = False
        self._ready = False
        self.t.currentCellChanged.connect(lambda r, c, pr, pc: self._load_pe(r))
        self.t.itemChanged.connect(self._item_changed)
        # คลิกครั้งเดียวแก้ได้เลย: ชื่อ/ลิงก์ = แก้ในช่อง (เคอร์เซอร์ตรงที่คลิก) · prompt = ไปกล่องด้านล่าง
        from aqt.qt import QAbstractItemView
        self.t.setEditTriggers(QAbstractItemView.EditTrigger.DoubleClicked
                               | QAbstractItemView.EditTrigger.EditKeyPressed
                               | QAbstractItemView.EditTrigger.AnyKeyPressed)
        self.t.cellClicked.connect(self._cell_clicked)
        self._tp = _TablePaste(self)
        self.t.installEventFilter(self._tp)
        for a in actions():
            self._row(a)
        # คลิกขวาที่แถว / เลขบรรทัด = เมนูลบ
        if on("row_menu"):
            from aqt.qt import Qt
            self._trash = []                     # แถวที่ลบไป (ไว้เอาคืน)
            for w in (self.t, self.t.verticalHeader()):
                w.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu)
            self.t.customContextMenuRequested.connect(
                lambda p: self._row_menu(self.t.rowAt(p.y()), self.t.viewport().mapToGlobal(p)))
            self.t.verticalHeader().customContextMenuRequested.connect(
                lambda p: self._row_menu(self.t.verticalHeader().logicalIndexAt(p),
                                         self.t.verticalHeader().mapToGlobal(p)))
        # ลากเลขบรรทัด (ซ้ายสุด) ขึ้น/ลง = ย้ายบรรทัด
        if on("row_drag"):
            vh = self.t.verticalHeader()
            vh.setSectionsMovable(True)
            vh.setToolTip("ลากเลขบรรทัดขึ้น/ลง เพื่อย้ายบรรทัด")
            from aqt.qt import Qt
            vh.setCursor(Qt.CursorShape.OpenHandCursor)
            vh.sectionMoved.connect(self._header_moved)
        if self.t.rowCount():
            self.t.setCurrentCell(0, 2)
        row = QHBoxLayout()
        for txt, fn in (("＋ เพิ่มบรรทัด", self._add_row), ("⧉ คัดลอกบรรทัด", self._dup_row),
                        ("－ ลบบรรทัดที่เลือก", self._del),
                        ("↑", lambda: self._move(-1)), ("↓", lambda: self._move(1)),
                        ("คืนค่าเดิม", self._reset), ("🧩 ส่วนเสริม Gemini", self._open_ext)):
            b = QPushButton(txt)
            b.clicked.connect(fn)
            row.addWidget(b)
        row.addStretch(1)
        self.saved = QLabel("")
        self.saved.setStyleSheet("color: gray;")
        row.addWidget(self.saved)
        bb = QDialogButtonBox(QDialogButtonBox.StandardButton.Close)
        bb.rejected.connect(self.reject)
        row.addWidget(bb)
        lay.addLayout(row)
        # แก้/วางแล้วบันทึกเอง ไม่ต้องกดยืนยัน
        from aqt.qt import QTimer
        self._timer = QTimer(self)
        self._timer.setSingleShot(True)
        self._timer.timeout.connect(self._save_now)
        self._ready = True

    def _row(self, a, at=None):
        r = self.t.rowCount() if at is None else at
        self.t.insertRow(r)
        for c, k in enumerate(("label", "url", "prefix", "prompt")):
            self.t.setItem(r, c, QTableWidgetItem(a.get(k, "")))
        box = QCheckBox()
        box.setChecked(bool(a.get("copy")))
        box.toggled.connect(lambda _=False: self._autosave())
        self.t.setCellWidget(r, 4, box)
        for col, key, opts in ((5, "mode", MODES), (6, "think", THINKS)):
            cb = QComboBox()
            for val, lab in opts:
                cb.addItem(lab, val)
            k = cb.findData(a.get(key, "") or "")
            cb.setCurrentIndex(max(0, k))
            cb.setToolTip("ใช้กับลิงก์ Gemini · \"ไม่เปลี่ยน\" = ตามที่ Gemini จำไว้")
            cb.currentIndexChanged.connect(lambda _=0: self._autosave())
            self.t.setCellWidget(r, col, cb)
        self._autosave()

    def _cell_clicked(self, r, c):
        from aqt.qt import QCursor, QLineEdit, QTimer
        if c == 3:
            self.pe.setFocus()
            cur = self.pe.textCursor()
            cur.movePosition(cur.MoveOperation.End)
            self.pe.setTextCursor(cur)
            return
        if c not in (0, 1, 2):
            return
        it = self.t.item(r, c)
        if it is None:
            it = QTableWidgetItem("")
            self.t.setItem(r, c, it)
        self.t.editItem(it)

        def place():
            w = QApplication.focusWidget()
            if isinstance(w, QLineEdit):
                w.deselect()
                w.setCursorPosition(w.cursorPositionAt(w.mapFromGlobal(QCursor.pos())))
        QTimer.singleShot(0, place)

    # ---- ประโยคที่ใช้ร่วมกันหลายแถว: คลุมดำ → แก้ที่เดียว แถวอื่นเปลี่ยนตาม
    SHARE_MIN = 12

    def _prompt(self, r):
        it = self.t.item(r, 3)
        return it.text() if it else ""

    def _sel_changed(self):
        if self._loading or not on("shared_prompt"):
            return
        cur = self.pe.textCursor()
        text = self.pe.toPlainText()
        if cur.hasSelection():
            a, b = cur.selectionStart(), cur.selectionEnd()
            sel = text[a:b]
            me = self.t.currentRow()
            rows = [r for r in range(self.t.rowCount())
                    if r != me and len(sel.strip()) >= self.SHARE_MIN and sel in self._prompt(r)]
            if rows:
                self._sh = {"s": sel, "pre": text[:a], "post": text[b:], "rows": rows}
                self.share_solo.setChecked(False)
            else:
                self._sh = None
        elif self._sh:
            p = cur.position()
            if p < len(self._sh["pre"]) or p > len(text) - len(self._sh["post"]):
                self._sh = None                    # เลื่อนออกนอกช่วงที่ใช้ร่วม = เลิกตาม
        self._paint_share()

    def _paint_share(self):
        from aqt.qt import QColor, QTextCursor, QTextEdit
        sh = self._sh
        live = bool(sh) and not self.share_solo.isChecked()
        sels = []
        if sh:
            text = self.pe.toPlainText()
            a, b = len(sh["pre"]), len(text) - len(sh["post"])
            if b > a and not self.pe.textCursor().hasSelection():
                es = QTextEdit.ExtraSelection()
                es.format.setBackground(QColor(139, 92, 246, 70 if live else 25))
                c = self.pe.textCursor()
                c.setPosition(a)
                c.setPosition(b, QTextCursor.MoveMode.KeepAnchor)
                es.cursor = c
                sels.append(es)
        self.pe.setExtraSelections(sels)
        rows = set(sh["rows"]) if live else set()
        was, self._loading = self._loading, True        # เปลี่ยนสีพื้นช่อง ≠ แก้ข้อความ (ไม่โหลดกล่องใหม่)
        self.t.blockSignals(True)
        for r in range(self.t.rowCount()):
            it = self.t.item(r, 3)
            if it is not None:
                it.setBackground(QColor(139, 92, 246, 60) if r in rows else QColor(0, 0, 0, 0))
        self.t.blockSignals(False)
        self._loading = was
        self.t.viewport().update()
        if sh:
            self.share_lbl.setText(f"ใช้ร่วม {len(sh['rows']) + 1} แถว · แก้ตรงนี้ = เปลี่ยนทุกแถว"
                                   if live else "แก้เฉพาะแถวนี้")
        self.share_lbl.setVisible(bool(sh))
        self.share_solo.setVisible(bool(sh))
        self.share_x.setVisible(bool(sh))

    def _share_off(self):
        self._sh = None
        c = self.pe.textCursor()
        c.clearSelection()
        self.pe.setTextCursor(c)
        self._paint_share()

    def _share_apply(self, new):
        sh = self._sh
        if not sh or self.share_solo.isChecked():
            return
        pre, post = sh["pre"], sh["post"]
        if not (new.startswith(pre) and new.endswith(post) and len(new) >= len(pre) + len(post)):
            self._sh = None                        # แก้นอกช่วง = เลิกตาม
            return
        x = new[len(pre):len(new) - len(post)]
        if x == sh["s"]:
            return
        self._loading = True
        for r in sh["rows"]:
            it = self.t.item(r, 3)
            if it is not None and sh["s"] in it.text():
                it.setText(it.text().replace(sh["s"], x, 1))
        self._loading = False
        sh["s"] = x
        if not x.strip():
            self._sh = None                        # ลบทิ้งหมด = จบ

    def _load_pe(self, r):
        self._sh = None
        if hasattr(self, "share_lbl"):
            self.share_lbl.hide()
            self.share_solo.hide()
            self.share_x.hide()
        self._loading = True
        it = self.t.item(r, 3) if r >= 0 else None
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
        it = self.t.item(r, 3)
        if it is None:
            it = QTableWidgetItem("")
            self.t.setItem(r, 3, it)
        self._loading = True
        it.setText(self.pe.toPlainText())
        self._loading = False
        if self._sh:
            self._share_apply(self.pe.toPlainText())
            self._paint_share()

    def _item_changed(self, it):
        self._autosave()
        # แก้ในตารางตรง ๆ → อัปเดตกล่องใหญ่ด้วย
        if not self._loading and it.column() in (0, 3) and it.row() == self.t.currentRow():
            self._load_pe(it.row())

    def _get(self, r):
        return {"label": (self.t.item(r, 0).text() if self.t.item(r, 0) else ""),
                "url": (self.t.item(r, 1).text() if self.t.item(r, 1) else ""),
                "prefix": (self.t.item(r, 2).text() if self.t.item(r, 2) else ""),
                "prompt": (self.t.item(r, 3).text() if self.t.item(r, 3) else ""),
                "copy": self.t.cellWidget(r, 4).isChecked(),
                "mode": self.t.cellWidget(r, 5).currentData() or "",
                "think": self.t.cellWidget(r, 6).currentData() or ""}

    def _add_row(self):
        self._row({"label": "✨ ใหม่", "url": "", "prefix": DEFAULT_PREFIX, "prompt": ""})
        self.t.setCurrentCell(self.t.rowCount() - 1, 0)

    def _open_ext(self):
        """เปิดโฟลเดอร์ส่วนเสริมเบราว์เซอร์ (ให้ ?prompt= ใช้ได้ในแชทเดิม / Gem)"""
        import os
        from aqt.qt import QDesktopServices, QMessageBox
        folder = os.path.join(os.path.dirname(__file__), "gemini_ext")
        QDesktopServices.openUrl(QUrl.fromLocalFile(folder))
        QMessageBox.information(self, "ส่วนเสริม Gemini",
            "วางลิงก์แชทเดิม / Gem ในช่องลิงก์ได้เลย เช่น\nhttps://gemini.google.com/app/xxxx\n\n"
            "ติดตั้งครั้งเดียว (Edge / Chrome):\n"
            "1. เปิด edge://extensions\n2. เปิด Developer mode\n"
            "3. Load unpacked → เลือกโฟลเดอร์ gemini_ext ที่เพิ่งเปิด\n"
            "4. ปิด \"Send to Gemini\" กันเติมซ้ำ")

    def _dup_row(self):
        """คัดลอกบรรทัดที่เลือก (หรือบรรทัดสุดท้าย) ไปเป็นบรรทัดใหม่ข้างล่าง"""
        r = self.t.currentRow()
        if r < 0:
            r = self.t.rowCount() - 1
        if r < 0:
            return self._add_row()
        self._row(dict(self._get(r)), at=r + 1)
        self.t.setCurrentCell(r + 1, 0)

    def _del(self):
        r = self.t.currentRow()
        if r >= 0:
            self.t.removeRow(r)
            self._autosave()

    def _move(self, d):
        r = self.t.currentRow()
        n = r + d
        if r < 0 or n < 0 or n >= self.t.rowCount():
            return
        a = self._get(r)
        self.t.removeRow(r)
        self._row(a, n)
        self.t.setCurrentCell(n, 0)
        self._autosave()

    def _row_menu(self, r, gpos):
        from aqt.qt import QMenu
        m = QMenu(self)
        if r >= 0:
            self.t.setCurrentCell(r, 0)
            name = self.t.item(r, 0).text() if self.t.item(r, 0) else ""
            m.addAction(f"🗑 ลบ \"{name}\"", lambda: self._del_at(r))
        if self._trash:
            last = self._trash[-1][1].get("label", "")
            m.addAction(f"↶ เอา \"{last}\" คืน", self._undo_del)
        if not m.isEmpty():
            m.exec(gpos)

    def _del_at(self, r):
        if 0 <= r < self.t.rowCount():
            if not hasattr(self, "_trash"):
                self._trash = []
            self._trash.append((r, self._get(r)))
            self.t.removeRow(r)
            if self.t.rowCount():
                self.t.selectRow(min(r, self.t.rowCount() - 1))
            self._autosave()

    def _undo_del(self):
        if self._trash:
            r, a = self._trash.pop()
            r = min(r, self.t.rowCount())
            self._row(a, r)
            self.t.setCurrentCell(r, 0)

    def _header_moved(self, _logical, old, new):
        """ลากเลขบรรทัดเสร็จ: คืนหัวแถวกลับที่เดิม แล้วย้ายข้อมูลจริง (ลำดับ = ลำดับในเมนู)"""
        vh = self.t.verticalHeader()
        vh.blockSignals(True)
        vh.moveSection(new, old)
        vh.blockSignals(False)
        if old == new:
            return
        a = self._get(old)
        self.t.removeRow(old)
        self._row(a, new)
        self.t.setCurrentCell(new, 0)
        self._autosave()

    def _reset(self):
        self.t.setRowCount(0)
        for a in DEFAULTS:
            self._row(dict(a))

    def _autosave(self):
        if getattr(self, "_ready", False):
            self._timer.start(300)

    def _save_now(self):
        if not getattr(self, "_ready", False):
            return
        c = cfg()
        c[CFG] = [self._get(r) for r in range(self.t.rowCount())]
        mw.addonManager.writeConfig(ADDON, c)
        self.saved.setText("บันทึกแล้ว ✓")

    def done(self, r):
        if getattr(self, "_ready", False) and self._timer.isActive():
            self._timer.stop()
            self._save_now()                 # ปิดหน้าต่าง = บันทึกตัวที่ค้างอยู่ด้วย
        super().done(r)

def open_dialog(parent=None):
    ActionsDialog(parent).exec()


gui_hooks.webview_will_show_context_menu.append(_on_webview_menu)
gui_hooks.editor_will_show_context_menu.append(_on_editor_menu)
