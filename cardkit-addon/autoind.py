"""
ป้ายนับถอยหลัง "เข้าท่องเอง" — วาดที่แถว deck ที่จะเข้า (ไม่เลื่อนหน้า · deck อยู่นอกจอ = ไม่วาด
· หน้า Decks วาดใหม่ = วาดต่อจากเวลาที่เหลือ ไม่เริ่มนับใหม่)
  auto_ind_row  = เส้นเขียววิ่งรอบแถว (ค่าเริ่มต้น)
  auto_ind_fill = สีเขียวไหลเต็มพื้นแถว
  auto_ind_ink  = ชื่อ deck ค่อย ๆ เปลี่ยนเป็นสีเขียว
  auto_ind_ring = วงแหวนเล็กหน้าชื่อ deck
"""

import time

from aqt import mw
from aqt.qt import QColor, QPainter, QPainterPath, QPen, QRectF, Qt, QTimer, QWidget

from .mqa import on

GREEN = QColor("#22c55e")
STYLES = ("auto_ind_row", "auto_ind_fill", "auto_ind_ink", "auto_ind_ring")

# did, total ms, left ms, row, fill, ink, ring  (total < 0 = ล้างอย่างเดียว)
_JS = r"""
(function(did, total, left, row, fill, ink, ring){
  ['ck-run', 'ck-fill'].forEach(function(id){ var e = document.getElementById(id); if (e) e.remove(); });
  document.querySelectorAll('.ck-ring').forEach(function(e){ e.remove(); });
  document.querySelectorAll('.ck-ink').forEach(function(e){
    e.classList.remove('ck-ink'); e.style.removeProperty('background'); e.style.removeProperty('animation');
    e.style.removeProperty('-webkit-background-clip'); e.style.removeProperty('background-clip');
    e.style.removeProperty('-webkit-text-fill-color');
  });
  if (total < 0) return;
  var tr = document.getElementById(String(did)); if (!tr || !tr.offsetParent) return;
  var r = tr.getBoundingClientRect();
  if (r.bottom < 0 || r.top > window.innerHeight) return;            // นอกจอ → ไม่วาด ไม่เลื่อนหน้า
  if (!document.getElementById('ck-run-css')) {
    var st = document.createElement('style'); st.id = 'ck-run-css';
    st.textContent = "@property --ckp{syntax:'<angle>';inherits:false;initial-value:0deg}"
      + "@keyframes ckfill{to{--ckp:360deg}}"
      + "@keyframes ckgrow{from{transform:scaleX(0)}to{transform:scaleX(1)}}"
      + "@keyframes ckink{from{background-size:0%% 100%%,100%% 100%%}to{background-size:100%% 100%%,100%% 100%%}}"
      + "#ck-run{position:absolute;pointer-events:none;border-radius:10px;padding:2px;z-index:9999;"
      + "background:conic-gradient(from -90deg,#22c55e var(--ckp),rgba(34,197,94,.12) 0);"
      + "-webkit-mask:linear-gradient(#000 0 0) content-box,linear-gradient(#000 0 0);"
      + "-webkit-mask-composite:xor;mask-composite:exclude}"
      + "#ck-fill{position:absolute;pointer-events:none;border-radius:8px;z-index:1;"
      + "background:rgba(34,197,94,.22);transform-origin:left}"
      + ".ck-ring{display:inline-block;width:12px;height:12px;border-radius:50%%;margin-right:6px;"
      + "vertical-align:-1px;background:conic-gradient(#22c55e var(--ckp),rgba(127,127,127,.3) 0)}";
    document.head.appendChild(st);
  }
  var dur = (total / 1000) + 's', delay = (-(total - left) / 1000) + 's';
  function anim(e, name){ e.style.animation = name + ' ' + dur + ' linear ' + delay + ' forwards'; }
  if (row) {
    var o = document.createElement('div'); o.id = 'ck-run';
    o.style.left = (r.left + window.scrollX - 4) + 'px'; o.style.top = (r.top + window.scrollY - 3) + 'px';
    o.style.width = (r.width + 4) + 'px'; o.style.height = (r.height + 2) + 'px';
    anim(o, 'ckfill'); document.body.appendChild(o);
  }
  if (fill) {
    var f = document.createElement('div'); f.id = 'ck-fill';
    f.style.left = (r.left + window.scrollX) + 'px'; f.style.top = (r.top + window.scrollY) + 'px';
    f.style.width = r.width + 'px'; f.style.height = r.height + 'px';
    anim(f, 'ckgrow'); document.body.appendChild(f);
  }
  var a = tr.querySelector('a.deck') || tr.querySelector('a');
  if (ink && a) {
    var c = getComputedStyle(a).color;
    a.classList.add('ck-ink');
    a.style.background = 'linear-gradient(#22c55e,#22c55e) no-repeat, linear-gradient(' + c + ',' + c + ')';
    a.style.webkitBackgroundClip = 'text'; a.style.backgroundClip = 'text';
    a.style.webkitTextFillColor = 'transparent';
    anim(a, 'ckink');
  }
  if (ring && a) {
    var g = document.createElement('span'); g.className = 'ck-ring';
    anim(g, 'ckfill'); a.parentNode.insertBefore(g, a);
  }
})(%d, %d, %d, %d, %d, %d, %d);
"""


class _Ind:
    def __init__(self):
        self.t0 = self.t1 = 0.0
        self.did = None

    def active(self):
        return self.did is not None

    def start(self, did, total_s):
        self.did = did
        self.t0 = time.monotonic()
        self.t1 = self.t0 + max(0.2, total_s)
        self.draw()

    def stop(self):
        if self.did is None:
            return
        self.did = None
        self._eval(0, -1, 0)

    def draw(self):
        """วาด (เรียกซ้ำตอนหน้า Decks วาดใหม่ → ต่อจากเวลาที่เหลือ)"""
        if self.did is None:
            return
        for delay in (0, 200, 700, 1400):        # แถวอาจขยับตอนซ่อน deck ว่าง → วาดซ้ำให้ตรง
            QTimer.singleShot(delay, self._draw_now)

    def _draw_now(self):
        if self.did is None or mw.state != "deckBrowser":
            return
        total = int((self.t1 - self.t0) * 1000)
        left = max(0, int((self.t1 - time.monotonic()) * 1000))
        self._eval(self.did, total, left)

    @staticmethod
    def _eval(did, total, left):
        flags = [1 if on(k) else 0 for k in STYLES]
        try:
            mw.deckBrowser.web.eval(_JS % (int(did or 0), total, left, *flags))
        except Exception:
            pass

    # ชื่อเดิม (เผื่อมีที่เรียก)
    draw_row = draw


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
        k = min(1.0, ((time.monotonic() - self.t0) % 3.4) / 3.0)
        W, H = self.width(), self.height()
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(60, 60, 60))
        p.drawRoundedRect(QRectF(0, 0, W, H), 8, 8)
        row = QRectF(8, 19, W - 16, 18)
        f = p.font()
        f.setPointSize(9)
        p.setFont(f)
        dim = QColor(140, 140, 140)
        p.setPen(dim)
        p.drawText(QRectF(18, 2, W, 16), Qt.AlignmentFlag.AlignVCenter, ".bio 1")
        p.drawText(QRectF(18, 38, W, 16), Qt.AlignmentFlag.AlignVCenter, ".bio 3")
        tx = 18
        if self.kind == "auto_ind_fill":
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(QColor(34, 197, 94, 60))
            p.drawRoundedRect(QRectF(row.left(), row.top(), row.width() * k, row.height()), 5, 5)
        if self.kind == "auto_ind_ring":
            c = QRectF(16, row.center().y() - 6, 12, 12)
            p.setPen(QPen(QColor(127, 127, 127, 90), 3))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawEllipse(c.adjusted(1.5, 1.5, -1.5, -1.5))
            pen = QPen(GREEN, 3)
            p.setPen(pen)
            p.drawArc(c.adjusted(1.5, 1.5, -1.5, -1.5), 90 * 16, int(-360 * 16 * k))
            tx = 34
        text_r = QRectF(tx, row.top(), W, row.height())
        p.setPen(QColor("#e6e6e6"))
        p.drawText(text_r, Qt.AlignmentFlag.AlignVCenter, ".bio 2")
        if self.kind == "auto_ind_ink":
            fm = p.fontMetrics()
            w = fm.horizontalAdvance(".bio 2")
            p.save()
            p.setClipRect(QRectF(tx, row.top(), w * k, row.height()))
            p.setPen(GREEN)
            p.drawText(text_r, Qt.AlignmentFlag.AlignVCenter, ".bio 2")
            p.restore()
        if self.kind == "auto_ind_row":
            path = QPainterPath()
            path.addRoundedRect(row, 5, 5)
            p.setPen(QPen(QColor(34, 197, 94, 50), 2))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawPath(path)
            sub = QPainterPath()
            pts = [path.pointAtPercent(i / 100 * k) for i in range(101)]
            sub.moveTo(pts[0])
            for pt in pts[1:]:
                sub.lineTo(pt)
            p.setPen(QPen(GREEN, 2))
            p.drawPath(sub)
        p.end()
