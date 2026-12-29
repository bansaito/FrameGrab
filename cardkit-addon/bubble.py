"""
ปุ่มลอย Rounds (แบบเดียวกับแอปมือถือ AnkiRounds)
------------------------------------------------
  • ปุ่มวงกลมลอยบนหน้าต่างหลัก แสดงเฉพาะหน้ารายการ deck และหน้าก่อนท่อง/Congratulations
  • 2 สถานะ: 📚 น้ำเงิน = รอบนี้ยังท่องไม่ครบ · ➕ เขียว = ครบรอบแล้ว · วงแหวน = ความคืบหน้ารอบ
  • จางลงเองเมื่อไม่ได้ใช้ · ชี้เมาส์/แตะ = ชัด · ลากย้ายได้ (จำตำแหน่ง)
  • คลิก = เมนู: ชุดหลัก (ชุดของ deck ที่ท่องล่าสุด → ไม่งั้นชุดที่ใช้ล่าสุด)
      [➕ อีก 1 รอบ] [↶ ย้อน / ↶ ยกเลิก] [↺ เริ่มใหม่]  👁 (กดค้าง = new · due)
      ชิปชื่อชุดอื่น (คลิก = สลับ) · ⚙️ ✕
"""

from aqt import gui_hooks, mw
from aqt.qt import (
    QColor, QEvent, QFrame, QHBoxLayout, QLabel, QPainter, QPen, QPoint, QPropertyAnimation, QPushButton,
    QMenu, QRectF, QScrollArea, Qt, QTimer, QVBoxLayout, QWidget,
)

from . import rounds as R

ON_KEY = "rounds_bubble"              # เปิด/ปิดปุ่มลอย (ค่าเริ่มต้น: เปิด)
POS_KEY = "rounds_bubble_pos"         # [x, y] ในหน้าต่างหลัก
LAST_KEY = "rounds_last_used"         # ชื่อชุดที่ใช้ล่าสุด
EDGE_KEY = "rounds_bubble_edge"       # ชิดขอบ ซ่อนครึ่งหนึ่งเมื่อไม่ได้ใช้ (ค่าเริ่มต้น: เปิด)
SIZE = 44
BLUE, GREEN = QColor("#2563EB"), QColor("#16A34A")
FADED = 0.35


def enabled():
    return bool(R._cfg().get(ON_KEY, True))


def edge_mode():
    return bool(R._cfg().get(EDGE_KEY, True))


def _set_cfg(key, val):
    c = R._cfg()
    c[key] = val
    mw.addonManager.writeConfig(R.ADDON, c)


# ---------------------------------------------------------------- data

def primary_group():
    """ชุดของ deck ที่ท่องล่าสุด (deck ที่เลือกอยู่) → ชุดที่ใช้ล่าสุด → ชุดแรก"""
    gs = R.groups()
    if not gs:
        return None
    g = R.group_for_current()
    if g is not None:
        return g
    last = R._cfg().get(LAST_KEY)
    return next((x for x in gs if x["name"] == last), gs[0])


def _live(g):
    return [d for d in g["decks"] if R._deck_name(d["did"])]


def capped_left(g):
    """การ์ดที่ยังท่องได้ในรอบนี้ (ตามเพดานปัจจุบัน แบบเลขที่ Anki แสดง)"""
    tree = mw.col.sched.deck_due_tree()
    n, seen = 0, set()
    for d in _live(g):
        if d["did"] in seen:
            continue
        seen.add(d["did"])
        node = mw.col.decks.find_deck_in_tree(tree, d["did"])
        if node is not None:
            n += node.review_count + node.learn_count + node.new_count
    return n


def undo(g):
    """↶ ย้อน 1 รอบ: เพดาน − ค่าเพิ่ม (ไม่ต่ำกว่าค่าเริ่ม)"""
    R._apply([(d["did"], max(int(d["base"]), R._limit(d["did"]) - int(d["step"]))) for d in _live(g)])
    R._after_change()
    R.tooltip(f"ย้อนแล้ว · {R.summary(g)}")


# ---------------------------------------------------------------- bubble

class Bubble(QWidget):
    def __init__(self):
        super().__init__(mw)
        self.setFixedSize(SIZE, SIZE)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setToolTip("📚 Rounds · คลิก = เมนู · ลากเพื่อย้าย")
        self.done = False
        self.progress = -1.0
        self.auto_p = -1.0           # นับถอยหลังเข้าท่องเอง (0..1) · -1 = ไม่นับ
        self.round_total = 0
        self.opacity = 1.0
        self._press = None
        self._dragged = False
        self.menu = None
        self._fade = QTimer(self)
        self._fade.setSingleShot(True)
        self._fade.timeout.connect(self.rest)
        self._tucked = False
        self._anim = QPropertyAnimation(self, b"pos", self)
        self._anim.setDuration(180)
        mw.installEventFilter(self)

    def menu_open(self):
        """เมนูยังเปิดอยู่ไหม (เมนูถูกลบทิ้งตอนปิด → เช็กอย่างปลอดภัย)"""
        m = self.menu
        if m is None:
            return False
        try:
            return m.isVisible()
        except RuntimeError:          # ถูกลบไปแล้ว
            self.menu = None
            return False

    # ---- look
    def _set_opacity(self, v):
        if self.menu_open():
            v = 1.0
        self.opacity = v
        self.update()

    def wake(self, ms=1500):
        self._set_opacity(1.0)
        self.tuck(False)
        self._fade.start(ms)

    def rest(self):
        """จาง + ซ่อนครึ่งหนึ่งที่ขอบ (ถ้าเปิดโหมดชิดขอบ)"""
        if self.menu_open() or self._press:
            return
        self._set_opacity(FADED)
        self.tuck(True)

    def paintEvent(self, _ev):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setOpacity(self.opacity)
        r = QRectF(2, 2, SIZE - 4, SIZE - 4)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(GREEN if self.done else BLUE)
        p.drawEllipse(r)
        if self.progress >= 0 and not self.done:
            pen = QPen(QColor(255, 255, 255, 70), 3)
            p.setPen(pen)
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawEllipse(r.adjusted(2, 2, -2, -2))
            pen.setColor(QColor("white"))
            pen.setCapStyle(Qt.PenCapStyle.RoundCap)
            p.setPen(pen)
            p.drawArc(r.adjusted(2, 2, -2, -2), 90 * 16, int(-360 * 16 * self.progress))
        if self.auto_p >= 0:                       # วงแหวนเขียวนับถอยหลังเข้าท่องเอง
            pen = QPen(QColor("#22c55e"), 3)
            pen.setCapStyle(Qt.PenCapStyle.RoundCap)
            p.setPen(pen)
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.setOpacity(1.0)
            p.drawArc(r.adjusted(1, 1, -1, -1), 90 * 16, int(-360 * 16 * self.auto_p))
        p.setPen(QColor("white"))
        f = p.font()
        f.setPointSize(14)
        p.setFont(f)
        p.drawText(r, Qt.AlignmentFlag.AlignCenter, "➕" if self.done else "📚")
        p.end()

    # ---- state
    def refresh(self):
        if mw.col is None:
            return
        g = primary_group()
        if g is None:
            self.done, self.progress = False, -1.0
        else:
            left = capped_left(g)
            if left > self.round_total or self.round_total == 0:
                self.round_total = left
            self.done = left == 0
            self.progress = (1 - left / self.round_total) if self.round_total else -1.0
        self.update()

    # ---- position
    def _clamp(self, pt):
        x = max(0, min(pt.x(), mw.width() - SIZE))
        y = max(30, min(pt.y(), mw.height() - SIZE))
        return QPoint(x, y)

    def home(self):
        """ตำแหน่งตอนแสดงเต็ม (โหมดชิดขอบ: ติดขอบซ้ายหรือขวาของหน้าต่าง)"""
        pos = R._cfg().get(POS_KEY)
        pt = self._clamp(QPoint(*pos) if pos else QPoint(mw.width() - SIZE - 24, mw.height() // 2))
        if edge_mode():
            pt.setX(0 if pt.x() + SIZE / 2 < mw.width() / 2 else mw.width() - SIZE)
        return pt

    def tuck(self, on, animate=True):
        on = bool(on) and edge_mode()
        target = self.home()
        if on:
            target.setX(-SIZE // 2 if target.x() == 0 else mw.width() - SIZE // 2)
        self._tucked = on
        self._anim.stop()
        if animate and self.isVisible():
            self._anim.setStartValue(self.pos())
            self._anim.setEndValue(target)
            self._anim.start()
        else:
            self.move(target)

    def place(self, tucked=False):
        self.tuck(tucked, animate=False)
        self.raise_()

    def eventFilter(self, obj, ev):
        if obj is mw and ev.type() == QEvent.Type.Resize and self.isVisible():
            self.tuck(self._tucked, animate=False)
        return False

    # ---- mouse
    def enterEvent(self, _ev):
        self._fade.stop()
        self._set_opacity(1.0)
        self.tuck(False)

    def leaveEvent(self, _ev):
        self._fade.start(1500)

    def _gp(self, ev):
        try:
            return ev.globalPosition().toPoint()
        except AttributeError:
            return ev.globalPos()

    def mousePressEvent(self, ev):
        if ev.button() == Qt.MouseButton.LeftButton:
            self._press = (self._gp(ev), self.pos())
            self._dragged = False

    def mouseMoveEvent(self, ev):
        if not self._press:
            return
        start, origin = self._press
        delta = self._gp(ev) - start
        if not self._dragged and delta.manhattanLength() > 4:
            self._dragged = True
        if self._dragged:
            self._anim.stop()
            self.move(self._clamp(origin + delta))

    def mouseReleaseEvent(self, ev):
        if not self._press:
            return
        self._press = None
        if self._dragged:
            _set_cfg(POS_KEY, [self.x(), self.y()])
            self.tuck(False)                 # โหมดชิดขอบ: ดีดไปติดขอบที่ใกล้สุด
            self._fade.start(1500)
            return
        self.toggle_menu()

    def _menu_gone(self, *_a):
        self.menu = None

    def toggle_menu(self, pick=None):
        if self.menu_open():
            self.menu.close()
            return
        self.menu = Menu(self, pick)
        self.menu.destroyed.connect(self._menu_gone)
        self.menu.show_beside(self)
        self._set_opacity(1.0)


# ---------------------------------------------------------------- menu

_CHIP = ("QPushButton{color:white;background:%s;border:none;border-radius:10px;padding:6px 12px;}"
         "QPushButton:hover{background:%s;}")
_before_reset = {}    # ชื่อชุด → {did: เพดานเดิม}  (ไว้ใช้กับ ↶ ยกเลิก)


def _chip(text, bg="#374151", hover="#4B5563", tip=None):
    b = QPushButton(text)
    b.setCursor(Qt.CursorShape.PointingHandCursor)
    b.setStyleSheet(_CHIP % (bg, hover))
    if tip:
        b.setToolTip(tip)
    return b


def _opt(key):
    from .mqa import on
    return on(key)


class _CupRing(QWidget):
    """☕ วงแหวนหดลงตามเวลาพักที่เหลือ (อยู่ข้างชิป ☕ m:ss) · ไม่ได้พัก = ซ่อน"""

    def __init__(self):
        super().__init__()
        self.setFixedSize(18, 18)
        self.frac = 0.0
        self.hide()

    def paintEvent(self, _ev):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        r = QRectF(2, 2, 14, 14)
        p.setPen(QPen(QColor(255, 255, 255, 30), 2.5))
        p.drawEllipse(r)
        pen = QPen(QColor("#FBBF24"), 2.5)
        pen.setCapStyle(Qt.PenCapStyle.RoundCap)
        p.setPen(pen)
        p.drawArc(r, 90 * 16, int(-360 * 16 * max(0.0, min(1.0, self.frac))))
        p.end()


class _HoverKeys(QWidget):
    """ชี้ปุ่มไหน = คีย์ลัดของปุ่มนั้นขึ้นจาง ๆ ที่มุมขวาล่าง · ปกติไม่เห็น"""

    def __init__(self, parent):
        super().__init__(parent)
        self.hide()
        self._labels = {}

    def add(self, w, key):
        lab = QLabel(key.replace("Space", "␣"), w)
        lab.setStyleSheet("color: rgba(209,213,219,0.55); font-size: 9px; background: transparent;")
        lab.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)
        lab.hide()
        self._labels[w] = lab
        w.installEventFilter(self)

    def eventFilter(self, w, ev):
        lab = self._labels.get(w)
        if lab is not None:
            t = ev.type()
            if t == QEvent.Type.Enter:
                lab.adjustSize()
                lab.move(w.width() - lab.width() - 4, w.height() - lab.height() - 1)
                lab.show()
                lab.raise_()
            elif t in (QEvent.Type.Leave, QEvent.Type.Hide):
                lab.hide()
        return False


class _HoverRow(QWidget):
    """แถวพรีเซ็ต: เมาส์เข้า = ชัด · ออก = จาง"""

    def __init__(self, menu):
        super().__init__()
        self.menu = menu
        menu._preset_hover = False
        self.setAttribute(Qt.WidgetAttribute.WA_Hover)

    def enterEvent(self, ev):
        self.menu._preset_hover = True
        self.menu._style_presets(True)
        super().enterEvent(ev)

    def leaveEvent(self, ev):
        self.menu._preset_hover = False
        self.menu._style_presets(False)
        super().leaveEvent(ev)


class Menu(QFrame):
    def __init__(self, bubble, pick=None):
        super().__init__(mw, Qt.WindowType.Popup | Qt.WindowType.FramelessWindowHint)
        self.bubble = bubble
        self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose)
        self.setStyleSheet("Menu{background:#1E222A;border:1px solid #333;border-radius:14px;}"
                           "QLabel{color:#B0B6C0;}")
        gs = R.groups()
        lay = QVBoxLayout(self)
        lay.setContentsMargins(12, 10, 12, 10)
        if not gs:
            lay.addWidget(QLabel("ยังไม่มีชุดท่อง"))
            b = _chip("⚙️ ตั้งค่าชุดท่อง…")
            b.clicked.connect(lambda: (self.close(), R.open_settings()))
            lay.addWidget(b)
            return
        g = next((x for x in gs if pick and x["name"] == pick), None) or primary_group()
        self.g = g

        # ชื่อชุด ……… 👁
        head = QHBoxLayout()
        name = QLabel(g["name"])
        head.addWidget(name, 1)
        eye = QPushButton()
        eye.setIcon(R._outline_icon("eye", QColor("#E5E7EB")))
        eye.setFlat(True)
        eye.setCursor(Qt.CursorShape.PointingHandCursor)
        eye.setStyleSheet("QPushButton{border:none;padding:2px 6px;}")
        _fx = __import__("aqt.qt", fromlist=["QGraphicsOpacityEffect"]).QGraphicsOpacityEffect(eye)
        _fx.setOpacity(0.4)
        eye.setGraphicsEffect(_fx)
        eye.pressed.connect(lambda: _fx.setOpacity(1.0))
        eye.released.connect(lambda: _fx.setOpacity(0.4))
        eye.setToolTip("กดค้าง = ดู new · due ทั้งหมด (วันนี้ + ค้าง) · คีย์ลัด: กดค้าง E")
        self._eye, self._eye_fx = eye, _fx
        eye.pressed.connect(lambda: self._peek(eye, True))
        eye.released.connect(lambda: self._peek(eye, False))
        head.addWidget(eye)
        lay.addLayout(head)
        self._peek_label = None

        # ปุ่มหลัก
        row = QHBoxLayout()
        row.setSpacing(6)
        from . import shortcuts as SC
        plus = _chip("➕ อีก 1 รอบ", "#2563EB", "#3B82F6",
                     f"อีก 1 รอบ: {SC.text('plus')} · Enter ก็ได้\n"
                     f"ไม่ต้องเปิดเมนู: {SC.text('plus_now')} · หน้าแรกกด {SC.text('study')} = ท่องชุดนี้")
        self._plus, self._undo_btn = plus, None
        plus.clicked.connect(lambda: self._do(lambda: R.bump(g)))
        row.addWidget(plus)
        if g["name"] in _before_reset:
            b = _chip("↶ ยกเลิก", tip="ยกเลิกการเริ่มใหม่ (กลับเป็นค่าก่อนกด ↺) · Z")
            b.clicked.connect(lambda: self._do(self._restore))
            row.addWidget(b)
            self._undo_btn = b
        elif R.round_of(g) > 1:
            b = _chip("↶ ย้อน", tip="ย้อน 1 รอบ (Z)")
            b.clicked.connect(lambda: self._do(lambda: undo(g)))
            row.addWidget(b)
            self._undo_btn = b
        rst = _chip("↺ เริ่มใหม่", tip="กลับเป็นค่าเริ่มต้น " + "/".join(str(d["base"]) for d in g["decks"]) + " (R)")
        self._rst = rst
        rst.clicked.connect(lambda: self._do(self._reset))
        row.addWidget(rst)
        row.addStretch(1)
        lay.addLayout(row)

        # พรีเซ็ต "เพิ่มครั้งละ" (1·1·1 / 2·1·1 …) · คลิก = สลับ · T = วนสลับ · ＋ = เก็บค่าตอนนี้เป็นพรีเซ็ต
        self._preset_chips = []
        try:
            from .mqa import on as _on
            if _on("step_presets"):
                box = _HoverRow(self)                  # จางมาก · ชี้เมาส์ที่แถวนี้แล้วชัด
                prow = QHBoxLayout(box)
                prow.setContentsMargins(0, 0, 0, 0)
                prow.setSpacing(4)
                self._preset_row = prow
                self._preset_lit = False
                self._build_presets()
                lay.addWidget(box)
        except Exception as e:
            print("[cardkit presets]", e)

        # ชุดอื่น: ชิปเล็ก (คลิก = สลับ)
        others = [x for x in gs if x["name"] != g["name"]]
        if others:
            line = QFrame()
            line.setFixedHeight(1)
            line.setStyleSheet("background:#33FFFFFF;")
            lay.addWidget(line)
            strip_w = QWidget()
            strip = QHBoxLayout(strip_w)
            strip.setContentsMargins(0, 0, 0, 0)
            strip.setSpacing(6)
            self._others = [o["name"] for o in others]
            for k, o in enumerate(others, 1):
                c = QPushButton()
                c.setCursor(Qt.CursorShape.PointingHandCursor)
                c.setToolTip((f"สลับไปชุด {o['name']} · กด {k} ที่หน้าแรก = เข้าไปท่องชุดนี้เลย")
                             if k <= 9 else f"สลับไปชุด {o['name']}")
                c.setStyleSheet("QPushButton{background:#2A2F38;border:none;border-radius:8px;}"
                                "QPushButton:hover{background:#374151;}")
                hl = QHBoxLayout(c)
                hl.setContentsMargins(10, 3, 10, 3)
                hl.setSpacing(6)
                nm = QLabel(o["name"])
                nm.setStyleSheet("color:#D1D5DB;font-size:12px;background:transparent;")
                hl.addWidget(nm)
                if k <= 9:
                    kn = QLabel(str(k))                      # เลขคีย์ลัดจาง ๆ
                    kn.setStyleSheet("color:#6B7280;font-size:10px;background:transparent;")
                    hl.addWidget(kn)
                for w in c.findChildren(QLabel):
                    w.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)
                c.setMinimumSize(hl.sizeHint())
                c.clicked.connect(lambda _=False, n=o["name"]: self._switch(n))
                strip.addWidget(c)
            strip.addStretch(1)
            sc = QScrollArea()
            sc.setWidget(strip_w)
            sc.setWidgetResizable(True)
            sc.setFrameShape(QFrame.Shape.NoFrame)
            sc.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
            sc.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
            sc.setStyleSheet("background:transparent;")
            sc.setFixedHeight(strip_w.sizeHint().height() + 4)
            lay.addWidget(sc)

        bottom = QHBoxLayout()
        gear = _chip("⚙️", "#2A2F38", "#374151", "ตั้งค่าชุดท่อง")
        gear.clicked.connect(lambda: (self.close(), R.open_settings()))
        close = _chip("✕", "#2A2F38", "#374151", "ปิด (Esc)")
        close.clicked.connect(self.close)
        bottom.addStretch(1)
        if R.can_undo_all():
            allb = _chip("↶ ทุกชุด", "#2A2F38", "#374151", "ยกเลิกการเริ่มใหม่ทุกชุด (กลับเป็นค่าก่อนกด) · Shift+R")
            allb.clicked.connect(lambda: self._do_all(R.undo_reset_all))
        else:
            allb = _chip("↺", "#2A2F38", "#374151", "เริ่มใหม่ทุกชุด: ทุกชุดกลับเป็นค่าเริ่มต้น เช่น 2/1/1 (Shift+R)")
            allb.clicked.connect(lambda: self._do_all(R.reset_all))
        cup = _chip("☕")
        cup.clicked.connect(self._toggle_pause)
        self._cup = cup
        self._cup_paused = None
        self._update_cup()
        self._cup_timer = QTimer(self)                  # นับถอยหลังทุกวินาที เช่น ☕ 9:45
        self._cup_timer.timeout.connect(self._update_cup)
        self._cup_timer.start(1000)
        if _opt("coffee_ring"):
            self._cup_ring = _CupRing()
            bottom.addWidget(self._cup_ring)
        bottom.addWidget(cup)
        if _opt("coffee_key") and _opt("coffee_hint"):
            from . import shortcuts as SC
            keys = SC.get("coffee")
            if keys:
                hint = QLabel(keys[0])                   # คีย์ลัดจาง ๆ ข้าง ☕
                hint.setStyleSheet("color: rgba(156,163,175,0.45); font-size: 10px; background: transparent;")
                hint.setToolTip("กด " + SC.text("coffee") + " = พัก / เลิกพัก")
                bottom.addWidget(hint)
        bottom.addWidget(allb)
        bottom.addWidget(gear)
        bottom.addWidget(close)
        lay.addLayout(bottom)
        self._allb = allb
        self._keyrow = None
        if _opt("menu_key_row"):
            from . import shortcuts as SC
            items = [("plus", "อีกรอบ"), ("reset", "เริ่มใหม่"), ("undo", "ย้อน"), ("preset", "พรีเซ็ต"),
                     ("eye", "ลูกตา")]
            if _opt("coffee_key"):
                items.append(("coffee", "พัก"))
            txt = " · ".join(f"{SC.get(c)[0]} {t}" for c, t in items if SC.get(c))
            if txt:
                self._keyrow = QLabel(txt)               # แถบคีย์ลัดรวม จาง ๆ · ชี้เมนู = ชัด
                self._keyrow.setAlignment(Qt.AlignmentFlag.AlignCenter)
                lay.addWidget(self._keyrow)
                self._paint_keyrow(False)
        if _opt("hover_keys") and not _opt("menu_key_row"):      # มีแถบคีย์รวมแล้ว ไม่ต้องขึ้นข้างปุ่ม
            from . import shortcuts as SC
            pairs = [(self._plus, SC.get("plus")[:1]), (self._rst, SC.get("reset")[:1]),
                     (self._undo_btn, SC.get("undo")[:1]), (allb, SC.get("reset_all")[:1]),
                     (self._eye, SC.get("eye")[:1]), (close, ["Esc"])]
            if _opt("coffee_key") and not _opt("coffee_hint"):
                pairs.append((cup, SC.get("coffee")[:1]))
            self._hk = _HoverKeys(self)
            for w, keys in pairs:
                if w is not None and keys:
                    self._hk.add(w, keys[0])
        # คีย์ลัดทำงานที่ตัวเมนู: ปุ่มไม่รับโฟกัส (กัน Enter ไปกดปุ่มที่โฟกัสอยู่)
        for w in self.findChildren(QPushButton):
            w.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.setFocusPolicy(Qt.FocusPolicy.StrongFocus)

    def _paint_keyrow(self, lit):
        if self._keyrow is not None:
            a = 0.85                                    # แสดงชัดตลอด
            self._keyrow.setStyleSheet(f"color: rgba(156,163,175,{a}); font-size: 10px; background: transparent;")

    def enterEvent(self, ev):
        self._paint_keyrow(True)
        super().enterEvent(ev)

    def leaveEvent(self, ev):
        self._paint_keyrow(False)
        super().leaveEvent(ev)

    def _toggle_pause(self):
        """☕ คลิก = พัก 10 นาทีทันที · พักอยู่แล้วคลิก = เลิกพัก"""
        from . import autostart as AS
        if AS.paused_left():
            AS.resume(quiet=True)
        else:
            AS.pause(10, quiet=True)   # ไม่มีป้าย · ดูเวลาที่ปุ่ม ☕ เลย
        self._update_cup()

    def _update_cup(self):
        from . import autostart as AS
        try:
            left = AS.paused_left()
        except Exception:
            left = 0
        cup = self._cup
        cup.setText(f"☕ {left // 60}:{left % 60:02d}" if left else "☕")
        ring = getattr(self, "_cup_ring", None)
        if ring is not None:
            ring.setVisible(bool(left))
            if left:
                ring.frac = left / max(left, AS.paused_total())
                ring.update()
        paused = bool(left)
        if paused != self._cup_paused:                 # เปลี่ยนสีเฉพาะตอนสถานะเปลี่ยน
            self._cup_paused = paused
            cup.setStyleSheet(_CHIP % (("#3B2F1E", "#4B3A22") if paused else ("#2A2F38", "#374151")))
            cup.setToolTip("พักอยู่ (ไม่เข้าท่องเอง) · คลิก = เลิกพัก" if paused
                           else "คลิก = พัก 10 นาที (ไม่เข้าท่องเองชั่วคราว)")

    # ---- คีย์ลัดตอนเมนูเปิด
    def keyPressEvent(self, ev):
        from . import keymap
        from . import shortcuts as SC
        k = ev.key()
        K = Qt.Key
        L = keymap.latin(ev)                     # ตำแหน่งปุ่ม → ใช้ได้ทั้งแป้นไทย/อังกฤษ
        if k in (K.Key_Return, K.Key_Enter) or ev.text() in ("+", "=") or SC.match(ev, "plus"):
            self._plus.click()
        elif SC.match(ev, "undo") and self._undo_btn is not None:
            self._undo_btn.click()
        elif SC.match(ev, "reset_all"):
            self._allb.click()
        elif SC.match(ev, "reset"):
            self._rst.click()
        elif SC.match(ev, "study") and mw.state == "deckBrowser":
            self._study(self.g["name"])                 # ท่องชุดหลัก (ชุดที่แสดงอยู่)
        elif SC.match(ev, "coffee") and _opt("coffee_key"):
            self._toggle_pause()                        # P = พัก 10 นาที / เลิกพัก
        elif SC.match(ev, "menu"):
            self.close()                                # ปุ่มเปิดเมนูอีกครั้ง = ปิด
        elif SC.match(ev, "preset") and getattr(self, "_preset_chips", None) is not None \
                and hasattr(self, "_preset_row"):
            self._cycle_preset()                        # T = สลับพรีเซ็ตเพิ่มครั้งละ
        elif SC.match(ev, "eye"):
            if not ev.isAutoRepeat():
                self._eye_fx.setOpacity(1.0)
                self._peek(self._eye, True)
        elif L and L.isdigit() and L != "0" and getattr(self, "_others", None) \
                and not (ev.modifiers() & Qt.KeyboardModifier.ShiftModifier):
            i = int(L) - 1
            if i < len(self._others):
                if mw.state == "deckBrowser":          # หน้าแรก: กดเลข = เข้าไปท่องชุดนั้นเลย
                    self._study(self._others[i])
                else:                                   # หน้าอื่น: สลับดูชุด
                    self._switch(self._others[i])
        elif k == K.Key_Escape:
            self.close()
        else:
            super().keyPressEvent(ev)

    def keyReleaseEvent(self, ev):
        from . import shortcuts as SC
        if SC.match(ev, "eye") and not ev.isAutoRepeat():
            self._eye_fx.setOpacity(0.4)
            self._peek(self._eye, False)
        else:
            super().keyReleaseEvent(ev)

    # ---- actions (ทำทันที ไม่มีการกดแทนเหมือนในมือถือ)
    def _do(self, fn):
        self.close()
        _set_cfg(LAST_KEY, self.g["name"])
        if fn != self._reset and fn != self._restore:
            _before_reset.pop(self.g["name"], None)       # กด ➕/↶ แล้ว ยกเลิกเริ่มใหม่ไม่ได้อีก
        fn()
        self.bubble.round_total = 0
        refresh()

    def _do_all(self, fn):
        self.close()
        _before_reset.clear()                 # ยกเลิกทีละชุดใช้ไม่ได้แล้วหลังทำทุกชุด
        fn()
        self.bubble.round_total = 0
        refresh()

    def _reset(self):
        _before_reset[self.g["name"]] = {d["did"]: R._limit(d["did"]) for d in _live(self.g)}
        R.reset(self.g)

    def _restore(self):
        prev = _before_reset.pop(self.g["name"], None)
        if not prev:
            return
        R._apply(list(prev.items()))
        R._after_change()
        R.tooltip(f"ยกเลิกการเริ่มใหม่แล้ว · {R.summary(self.g)}")

    def _study(self, name):
        g = next((x for x in R.groups() if x["name"] == name), None)
        self.close()
        if g is not None:
            _set_cfg(LAST_KEY, name)
            QTimer.singleShot(0, lambda: R.study_set(g))

    # ---- พรีเซ็ต "เพิ่มครั้งละ"
    # ตัวเลขเปล่า ไม่มีกรอบ สีเทาจาง · ตัวที่ใช้อยู่ = เขียวจาง
    _PCHIP = ("QPushButton{color:%s;background:transparent;border:none;padding:0 4px;font-size:11px;}"
              "QPushButton:hover{color:%s;}")

    def _build_presets(self):
        row = self._preset_row
        while row.count():
            it = row.takeAt(0)
            if it.widget():
                it.widget().hide()
                it.widget().deleteLater()
        self._preset_chips = []
        cur = R.preset_index(self.g)
        for i, p in enumerate(R.step_presets()):
            b = QPushButton(R.preset_text(p))
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            b.setFlat(True)
            b._ck_active = (i == cur)
            row.addWidget(b)
            self._preset_chips.append(b)
            b.clicked.connect(lambda _=False, p=p: self._use_preset(p))
            b.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu)
            b.customContextMenuRequested.connect(lambda _pos, b=b, p=p: self._preset_menu(b, p))
        row.addStretch(1)
        self._style_presets()
        self.adjustSize()

    def _style_presets(self, lit=None):
        """ปกติจางมากแทบมองไม่เห็น · ชี้เมาส์ที่แถว (หรือเพิ่งกด T) = ชัด"""
        if lit is not None:
            self._preset_lit = lit
        lit = self._preset_lit
        for b in self._preset_chips:
            if lit:
                c = ("#86EFAC", "#BBF7D0") if b._ck_active else ("#9CA3AF", "#D1D5DB")
            else:
                c = ("rgba(134,239,172,0.22)", "#86EFAC") if b._ck_active else ("rgba(156,163,175,0.12)", "#9CA3AF")
            b.setStyleSheet(self._PCHIP % c)

    def _flash_presets(self):
        """กด T แล้วให้เห็นชัดแป๊บนึงว่าเปลี่ยนเป็นอะไร"""
        self._style_presets(True)
        QTimer.singleShot(1500, lambda: self._style_presets(False) if not self._preset_hover else None)

    def _preset_menu(self, btn, p):
        """คลิกขวาที่ตัวเลข: ลบ / เก็บค่าตอนนี้เป็นพรีเซ็ตใหม่"""
        m = QMenu(self)
        cur = R.group_steps(self.g)
        if R.preset_index(self.g) < 0 and cur and any(cur):
            m.addAction(f"เก็บค่าตอนนี้ {R.preset_text(cur)} เป็นพรีเซ็ต", self._add_preset)
        m.addAction(f"ลบ {R.preset_text(p)}", lambda: self._del_preset(p))
        m.exec(btn.mapToGlobal(btn.rect().bottomLeft()))

    def _use_preset(self, p):
        R.apply_step_preset(self.g, p)
        self._build_presets()

    def _cycle_preset(self):
        ps = R.step_presets()
        if not ps:
            return
        i = R.preset_index(self.g)
        self._use_preset(ps[(i + 1) % len(ps)])
        self._flash_presets()

    def _add_preset(self):
        cur = R.group_steps(self.g)
        ps = R.step_presets()
        if R.preset_index(self.g) < 0 and cur and any(cur):
            ps.append(cur)
            R.save_step_presets(ps)
            self._build_presets()
        else:
            self.close()
            R.open_settings()

    def _del_preset(self, p):
        ps = [x for x in R.step_presets() if x != p]
        R.save_step_presets(ps)
        self._build_presets()

    def _switch(self, name):
        b = self.bubble
        self.close()
        QTimer.singleShot(0, lambda: b.toggle_menu(pick=name))

    def _peek(self, eye, show):
        if not show:
            if self._peek_label is not None:
                self._peek_label.close()
                self._peek_label = None
            return
        lab = QLabel(_peek_html(self.g), None, Qt.WindowType.ToolTip)
        lab.setStyleSheet("QLabel{background:#111318;color:white;border-radius:8px;padding:6px 10px;}")
        lab.adjustSize()
        gp = eye.mapToGlobal(QPoint(0, 0))
        lab.move(gp.x() - lab.width() + eye.width(), gp.y() - lab.height() - 6)
        lab.show()
        self._peek_label = lab

    def show_beside(self, bubble):
        self.adjustSize()
        bp = bubble.mapToGlobal(QPoint(0, 0))
        scr = bubble.screen().availableGeometry()
        x = bp.x() + SIZE + 8
        if x + self.width() > scr.right():
            x = bp.x() - self.width() - 8
        y = min(bp.y(), scr.bottom() - self.height())
        self.move(max(scr.left(), x), max(scr.top(), y))
        self.show()
        self.setFocus()          # ไม่ activateWindow: บน Mac จะทำให้แถบเมนูบนสุดหายเหลือแค่ Anki/Edit

    def closeEvent(self, ev):
        self._peek(None, False)
        # คืนโฟกัสให้หน้าต่างหลัก (Mac: แถบเมนู File/Tools/CardKit/Rounds กลับมา)
        QTimer.singleShot(0, lambda: (mw.activateWindow(), mw.raise_()))
        self.bubble.wake()
        super().closeEvent(ev)


def _peek_html(g):
    """new (น้ำเงิน) · due ทั้งหมด = วันนี้ + ค้าง + learn (เขียว)"""
    import html as _h
    cn, _cl, cr = R._state_colors()
    try:
        rows = R.due_counts(g)
    except Exception as e:
        return f"นับไม่ได้: {e}"

    def num(v, c):
        return f"<b style='color:{c if v else '#6B7280'}'>{v}</b>"

    out = ["<span style='color:#9CA3AF'>new · due (วันนี้ + ค้าง)</span>"]
    tn = td = 0
    for name, new, learn, due in rows:
        tn += new
        td += learn + due
        out.append(f"{_h.escape(name)}&nbsp;&nbsp;{num(new, cn)}&nbsp;&nbsp;{num(learn + due, cr)}")
    if len(rows) > 1:
        out.append(f"รวม&nbsp;&nbsp;{num(tn, cn)}&nbsp;&nbsp;{num(td, cr)}")
    return "<br>".join(out)


# ---------------------------------------------------------------- wiring

_bubble = None
_timer = None


def _should_show():
    return enabled() and mw.col is not None and mw.state in ("deckBrowser", "overview")


def refresh(*_args):
    global _bubble
    if not _should_show():
        if _bubble is not None:
            _bubble.hide()
            if _bubble.menu_open():
                _bubble.menu.close()
        return
    if _bubble is None:
        _bubble = Bubble()
        _bubble.place()
        _bubble.show()
        _bubble.wake(2500)      # เพิ่งเปิดโปรแกรม: ชัดครั้งแรก แล้วจาง
    elif not _bubble.isVisible():
        _bubble.place(tucked=True)
        _bubble.show()
        _bubble._set_opacity(FADED)   # กลับมาหน้าแรกหลังท่อง: จาง + ซ่อนที่ขอบ ไม่เด้ง
    _bubble.raise_()
    try:
        _bubble.refresh()
    except Exception as e:
        print("[rounds bubble]", e)


def refresh_soon(*_args):
    """รวมการเรียกถี่ ๆ (เช่นหลัง sync) เป็นครั้งเดียว"""
    global _timer
    if _timer is None:
        _timer = QTimer(mw)
        _timer.setSingleShot(True)
        _timer.timeout.connect(refresh)
    _timer.start(300)


# ---------------------------------------------------------------- คีย์ลัด G = เปิด/ปิดเมนูปุ่มลอย




def _on_g():
    if not _should_show() or _bubble is None:
        return
    _bubble._fade.stop()
    _bubble._set_opacity(1.0)
    _bubble.tuck(False, animate=False)
    _bubble.toggle_menu()


def _on_coffee():
    """P = พัก 10 นาที (เปิดเมนูให้เห็น ☕ นับถอยหลัง) · พักอยู่แล้ว = เลิกพัก"""
    from . import autostart as AS
    if AS.paused_left():
        AS.resume(quiet=True)
    else:
        AS.pause(10, quiet=True)
        if _bubble is not None and _should_show() and not _bubble.menu_open():
            _bubble._fade.stop()
            _bubble._set_opacity(1.0)
            _bubble.tuck(False, animate=False)
            _bubble.toggle_menu()
    if _bubble is not None and _bubble.menu_open():
        try:
            _bubble.menu._update_cup()
        except Exception:
            pass


def _on_shift_g():
    """Shift+G = อีก 1 รอบ ของชุดหลักทันที (ไม่ต้องเปิดเมนู)"""
    if not _should_show() or _bubble is None:
        return
    try:
        if _bubble.menu_open():
            _bubble.menu._plus.click()
            return
        m = Menu(_bubble)                        # สร้างแบบไม่โชว์ แล้วกด ➕ ให้
        m._plus.click()
    except Exception as e:
        print("[rounds bubble] Shift+G", e)


_qs = []          # QShortcut ที่สร้างไว้ (สร้างใหม่ทุกครั้งที่เปลี่ยนคีย์ลัด)
_km_keys = []     # ปุ่มที่ลงทะเบียนกับ keymap (แป้นไทย)


def _setup_g_shortcut(rebuild=False):
    """ปุ่มเปิดเมนู / อีก 1 รอบทันที — ใช้ได้เฉพาะหน้ารายการ deck / หน้าก่อนท่อง"""
    from aqt.qt import QShortcut, QKeySequence
    from . import keymap
    from . import shortcuts as SC
    global _qs, _km_keys
    if rebuild or not _qs:
        for q in _qs:
            q.setEnabled(False)
            q.setParent(None)
        for st in ("deckBrowser", "overview"):
            keymap.unregister_state(st, _km_keys)
        _qs, _km_keys = [], []
        def _auto_toggle():
            from . import autostart as AS
            AS.toggle()
        cmds = [("menu", _on_g), ("plus_now", _on_shift_g), ("auto_toggle", _auto_toggle)]
        if _opt("coffee_key"):
            cmds.append(("coffee", _on_coffee))
        taken = set(SC.get("coffee")) if _opt("coffee_key") else set()
        for cmd, fn in cmds:
            for key in SC.get(cmd):
                if cmd == "auto_toggle" and key in taken:
                    continue                             # ปุ่มเดียวกับ ☕ → ให้ ☕ ก่อน
                q = QShortcut(QKeySequence(key), mw)
                q.activated.connect(fn)
                _qs.append(q)
                keymap.register(["deckBrowser", "overview"], key, fn)   # แป้นไทยก็ได้
                _km_keys.append(key)
    for q in _qs:
        q.setEnabled(_should_show())


def reload_shortcuts():
    _setup_g_shortcut(rebuild=True)


def set_edge(on):
    _set_cfg(EDGE_KEY, bool(on))
    if _bubble is not None:
        _bubble.wake()


def set_enabled(on):
    _set_cfg(ON_KEY, bool(on))
    refresh()
    try:
        _setup_g_shortcut()
    except Exception:
        pass


def _on_state(new_state, _old_state):
    refresh_soon()
    try:
        _setup_g_shortcut()
    except Exception as e:
        print("[rounds bubble] G", e)


gui_hooks.state_did_change.append(_on_state)
gui_hooks.operation_did_execute.append(lambda *_a: refresh_soon())
gui_hooks.profile_did_open.append(refresh_soon)
