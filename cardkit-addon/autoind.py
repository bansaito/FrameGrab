"""
ป้ายนับถอยหลัง "เข้าท่องเอง" (แทนเส้นวิ่งรอบแถว deck · ไม่แตะหน้า Decks ไม่เลื่อนหน้า หน้าวาดใหม่ก็ไม่หาย)
  bar     = แถบบางขอบบนหน้าต่าง (ค่าเริ่มต้น)
  bubble  = วงแหวนหมุนบนปุ่มลอย Rounds (กดปุ่ม = เข้าเลย)
  toolbar = ขีดเต็มใต้คำ "Decks" บนแถบด้านบน
  pill    = ป้ายเล็กกลางล่าง ▶ ชื่อ deck
"""

import time

from aqt import mw
from aqt.qt import QColor, QPainter, QPoint, QRectF, Qt, QTimer, QWidget

from .mqa import on

GREEN = QColor("#22c55e")
STYLES = ("auto_ind_row", "auto_ind_bar", "auto_ind_bubble", "auto_ind_toolbar", "auto_ind_pill")


class _Overlay(QWidget):
    """วาดทับหน้าเว็บ (ไม่รับคลิก)"""

    def __init__(self, kind):
        super().__init__(mw)
        self.kind = kind
        self.p = 0.0
        self.text = ""
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)
        self.hide()

    def place(self):
        web = mw.web
        tl = web.mapTo(mw, QPoint(0, 0))
        if self.kind == "bar":
            self.setGeometry(tl.x(), tl.y(), web.width(), 3)
        else:
            fm = self.fontMetrics()
            w = fm.horizontalAdvance(self.text) + 32
            h = fm.height() + 12
            self.setGeometry(tl.x() + (web.width() - w) // 2, tl.y() + web.height() - h - 18, w, h)
        self.raise_()

    def paintEvent(self, _ev):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setPen(Qt.PenStyle.NoPen)
        if self.kind == "bar":
            p.setBrush(GREEN)
            p.drawRect(QRectF(0, 0, self.width() * self.p, self.height()))
        else:
            r = QRectF(0.5, 0.5, self.width() - 1, self.height() - 1)
            p.setBrush(QColor(40, 40, 40, 230))
            p.setPen(QColor(255, 255, 255, 40))
            p.drawRoundedRect(r, r.height() / 2, r.height() / 2)
            p.setPen(QColor("#e6e6e6"))
            p.drawText(r, Qt.AlignmentFlag.AlignCenter, self.text)
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(GREEN)
            inset = r.height() / 2
            p.drawRoundedRect(QRectF(inset, r.bottom() - 3, (r.width() - 2 * inset) * self.p, 2.5), 1, 1)
        p.end()


# เส้นเขียววิ่งรอบแถว deck (ไม่เลื่อนหน้า · deck อยู่นอกจอ = ไม่วาด) · total/left เป็น ms
_ROW_JS = r"""
(function(did, total, left){
  var old = document.getElementById('ck-run'); if (old) old.remove();
  if (total < 0) return;
  var tr = document.getElementById(String(did)); if (!tr || !tr.offsetParent) return;
  if (!document.getElementById('ck-run-css')) {
    var st = document.createElement('style'); st.id = 'ck-run-css';
    st.textContent = "@property --ckp{syntax:'<angle>';inherits:false;initial-value:0deg}"
      + "@keyframes ckfill{to{--ckp:360deg}}"
      + "#ck-run{position:absolute;pointer-events:none;border-radius:10px;padding:2px;z-index:9999;"
      + "background:conic-gradient(from -90deg,#22c55e var(--ckp),rgba(34,197,94,.12) 0);"
      + "-webkit-mask:linear-gradient(#000 0 0) content-box,linear-gradient(#000 0 0);"
      + "-webkit-mask-composite:xor;mask-composite:exclude}";
    document.head.appendChild(st);
  }
  var r = tr.getBoundingClientRect();
  var o = document.createElement('div'); o.id = 'ck-run';
  o.style.left = (r.left + window.scrollX - 4) + 'px'; o.style.top = (r.top + window.scrollY - 3) + 'px';
  o.style.width = (r.width + 4) + 'px'; o.style.height = (r.height + 2) + 'px';
  o.style.animation = 'ckfill ' + (total / 1000) + 's linear forwards';
  o.style.animationDelay = (-(total - left) / 1000) + 's';
  document.body.appendChild(o);
})(%d, %d, %d);
"""

_TB_JS = r"""
(function(ms){
  var o = document.getElementById('ck-tb-run'); if (o) o.remove();
  if (ms < 0) return;
  var a = document.getElementById('decks') || document.querySelector('.hitem');
  if (!a) return;
  if (!document.getElementById('ck-tb-css')) {
    var st = document.createElement('style'); st.id = 'ck-tb-css';
    st.textContent = '@keyframes cktbfill{from{transform:scaleX(0)}to{transform:scaleX(1)}}'
      + '#ck-tb-run{position:fixed;height:2px;background:#22c55e;transform-origin:left;pointer-events:none;z-index:99}';
    document.head.appendChild(st);
  }
  var r = a.getBoundingClientRect();
  o = document.createElement('div'); o.id = 'ck-tb-run';
  o.style.left = (r.left + 4) + 'px'; o.style.width = (r.width - 8) + 'px'; o.style.top = (r.bottom - 3) + 'px';
  o.style.animation = 'cktbfill ' + (ms / 1000) + 's linear forwards';
  document.body.appendChild(o);
})(%d);
"""


class _Ind:
    def __init__(self):
        self.t0 = self.t1 = 0.0
        self.did = None
        self.bar = self.pill = None
        self.timer = QTimer(mw)
        self.timer.timeout.connect(self._frame)

    def active(self):
        return self.did is not None

    def start(self, did, total_s):
        self.stop()
        self.did = did
        self.t0 = time.monotonic()
        self.t1 = self.t0 + max(0.2, total_s)
        if on("auto_ind_bar"):
            self.bar = self.bar or _Overlay("bar")
            self.bar.p = 0.0
            self.bar.place()
            self.bar.show()
        if on("auto_ind_pill"):
            self.pill = self.pill or _Overlay("pill")
            try:
                name = mw.col.decks.name(did).split("::")[-1]
            except Exception:
                name = ""
            self.pill.text = "▶ " + name
            self.pill.p = 0.0
            self.pill.place()
            self.pill.show()
        if on("auto_ind_toolbar"):
            self._toolbar(int(total_s * 1000))
        if on("auto_ind_row"):
            self.draw_row()
        if on("auto_ind_bubble"):
            b = self._bubble()
            if b is not None:
                b.auto_p = 0.0
                try:
                    b.wake(int(total_s * 1000) + 800)
                except Exception:
                    pass
        self.timer.start(16)

    def stop(self):
        was = self.did is not None
        self.did = None
        self.timer.stop()
        for w in (self.bar, self.pill):
            if w is not None:
                w.hide()
        b = self._bubble()
        if b is not None and getattr(b, "auto_p", -1) >= 0:
            b.auto_p = -1.0
            b.update()
        if was:
            self._toolbar(-1)
            self._row_js(0, -1, 0)

    def _frame(self):
        if mw.state != "deckBrowser":
            self.stop()
            return
        p = min(1.0, (time.monotonic() - self.t0) / (self.t1 - self.t0))
        for w in (self.bar, self.pill):
            if w is not None and w.isVisible():
                w.p = p
                w.place()
                w.update()
        b = self._bubble()
        if b is not None and on("auto_ind_bubble"):
            b.auto_p = p
            b.update()

    def draw_row(self):
        """วาดเส้นรอบแถว (เรียกซ้ำตอนหน้า Decks วาดใหม่ → ต่อจากเวลาที่เหลือ ไม่เริ่มนับใหม่)"""
        if self.did is None or not on("auto_ind_row"):
            return
        total = int((self.t1 - self.t0) * 1000)
        for delay in (0, 200, 700, 1400):        # แถวอาจขยับตอนซ่อน deck ว่าง → วาดซ้ำให้ตรง
            QTimer.singleShot(delay, self._draw_row_now)

    def _draw_row_now(self):
        if self.did is None or mw.state != "deckBrowser":
            return
        total = int((self.t1 - self.t0) * 1000)
        left = max(0, int((self.t1 - time.monotonic()) * 1000))
        self._row_js(self.did, total, left)

    @staticmethod
    def _row_js(did, total, left):
        try:
            mw.deckBrowser.web.eval(_ROW_JS % (int(did or 0), total, left))
        except Exception:
            pass

    @staticmethod
    def _bubble():
        try:
            from . import bubble
            b = bubble._bubble
            return b if b is not None and b.isVisible() else None
        except Exception:
            return None

    @staticmethod
    def _toolbar(ms):
        try:
            mw.toolbar.web.eval(_TB_JS % ms)
        except Exception:
            pass


_ind = None


def ind():
    global _ind
    if _ind is None:
        _ind = _Ind()
    return _ind


# ---------------------------------------------------------------- ตัวอย่างในหน้าตั้งค่า

class Preview(QWidget):
    """อนิเมชันตัวอย่างเล็ก ๆ ข้างสวิตช์ในหน้าตั้งค่า"""

    def __init__(self, kind, parent=None):
        super().__init__(parent)
        self.kind = kind
        self.setFixedSize(150, 56)
        self.t0 = time.monotonic()
        self._t = QTimer(self)
        self._t.timeout.connect(self.update)
        self._t.start(33)

    def paintEvent(self, _ev):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        k = ((time.monotonic() - self.t0) % 3.4) / 3.0
        k = min(1.0, k)
        W, H = self.width(), self.height()
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(60, 60, 60))
        p.drawRoundedRect(QRectF(0, 0, W, H), 8, 8)
        p.setBrush(QColor(110, 110, 110))
        if self.kind == "auto_ind_toolbar":
            p.setPen(QColor("#e6e6e6"))
            f = p.font()
            f.setPointSize(9)
            p.setFont(f)
            p.drawText(QRectF(0, 4, W, 16), Qt.AlignmentFlag.AlignCenter, "Decks   Add   Browse")
            p.setPen(Qt.PenStyle.NoPen)
            fm = p.fontMetrics()
            x0 = (W - fm.horizontalAdvance("Decks   Add   Browse")) / 2
            p.setBrush(GREEN)
            p.drawRect(QRectF(x0, 20, fm.horizontalAdvance("Decks") * k, 2))
            p.setBrush(QColor(110, 110, 110))
            for i, w in enumerate((0.8, 0.6)):
                p.drawRoundedRect(QRectF(12, 30 + i * 10, (W - 24) * w, 4), 2, 2)
        else:
            for i, w in enumerate((0.85, 0.7, 0.5)):
                p.drawRoundedRect(QRectF(12, 10 + i * 10, (W - 24) * w, 4), 2, 2)
        if self.kind == "auto_ind_row":
            from aqt.qt import QPainterPath, QPen
            r = QRectF(8, 18, W - 16, 14)
            path = QPainterPath()
            path.addRoundedRect(r, 5, 5)
            pen = QPen(QColor(34, 197, 94, 50), 2)
            p.setPen(pen)
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawPath(path)
            pen = QPen(GREEN, 2)
            p.setPen(pen)
            n = max(1, int(path.length() * k))
            sub = QPainterPath()
            pts = [path.pointAtPercent(i / 100 * k) for i in range(101)]
            sub.moveTo(pts[0])
            for pt in pts[1:]:
                sub.lineTo(pt)
            p.drawPath(sub)
        if self.kind == "auto_ind_bar":
            p.setBrush(GREEN)
            p.drawRect(QRectF(0, 0, W * k, 3))
        elif self.kind == "auto_ind_bubble":
            r = QRectF(W - 36, H - 34, 28, 28)
            p.setBrush(QColor(55, 138, 221))
            p.drawEllipse(r)
            pen = p.pen()
            from aqt.qt import QPen
            pen = QPen(GREEN, 3)
            pen.setCapStyle(Qt.PenCapStyle.RoundCap)
            p.setPen(pen)
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawArc(r.adjusted(-3, -3, 3, 3), 90 * 16, int(-360 * 16 * k))
        elif self.kind == "auto_ind_pill":
            r = QRectF(W / 2 - 34, H - 22, 68, 18)
            p.setBrush(QColor(35, 35, 35))
            p.setPen(QColor(255, 255, 255, 50))
            p.drawRoundedRect(r, 9, 9)
            p.setPen(QColor("#e6e6e6"))
            f = p.font()
            f.setPointSize(8)
            p.setFont(f)
            p.drawText(r, Qt.AlignmentFlag.AlignCenter, "▶ .bio 1")
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(GREEN)
            p.drawRect(QRectF(r.left() + 8, r.bottom() - 3, (r.width() - 16) * k, 2))
        p.end()
