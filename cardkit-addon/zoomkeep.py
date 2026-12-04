"""
หน้าท่อง: จำการซูมไว้ใช้กับทุกการ์ด (ไม่รีเซ็ตตอนเปลี่ยนการ์ด / ออกแล้วกลับมาท่องใหม่)
ซูมได้ทาง: ถ่างนิ้วบนแทร็กแพด (ซูมด้วย CSS ในหน้า ไม่ใช่ซูมชั่วคราวของเบราว์เซอร์) · Ctrl(⌘)+ลูกกลิ้ง · ⌘= / ⌘- (View → Zoom In/Out) · ⌘0 = กลับ 100%
หน้า Decks ใช้ขนาดของตัวเอง ไม่โดนซูมของหน้าท่อง
"""

from aqt import gui_hooks, mw
from aqt.qt import QApplication, QEvent, QObject, Qt, QTimer

from .mqa import ADDON, cfg, on

CFG = "review_zoom"
_MIN, _MAX = 0.5, 3.0
_state = {"other": None, "patched": False}


def _saved():
    try:
        return max(_MIN, min(_MAX, float(cfg().get(CFG, 1.0))))
    except (TypeError, ValueError):
        return 1.0


def _save(z):
    c = cfg()
    c[CFG] = round(z, 3)
    try:
        mw.addonManager.writeConfig(ADDON, c)
    except Exception:
        pass


def _active():
    return on("zoom_keep") and mw.state == "review" and getattr(mw, "web", None) is not None


def _set(z, save=True):
    z = max(_MIN, min(_MAX, z))
    _orig_set(z)
    if save:
        _save(z)


def _orig_set(z):
    try:
        type(mw.web).setZoomFactor(mw.web, z)          # ตัวจริงของ Qt (ข้ามตัวที่เราห่อไว้)
    except Exception:
        pass


def _apply():
    if _active() and abs(mw.web.zoomFactor() - _saved()) > 0.001:
        _orig_set(_saved())


def _patch_web():
    """ห่อ setZoomFactor ของ mw.web → ⌘= / ⌘- / ⌘0 ของ Anki ระหว่างท่องจะถูกจำไว้"""
    if _state["patched"] or getattr(mw, "web", None) is None:
        return
    _state["patched"] = True

    def set_zoom(z):
        if _active():
            _set(z)
            if abs(z - 1.0) < 0.001:                   # ⌘0 = กลับ 100% ทั้งหมด (รวมที่ถ่างนิ้วไว้)
                _on_msg(None, "ckpinch:1", None)
                _apply_pinch(1.0)
        else:
            _orig_set(z)

    mw.web.setZoomFactor = set_zoom


class _Filter(QObject):
    def eventFilter(self, obj, ev):
        t = ev.type()
        if t not in (QEvent.Type.Wheel, QEvent.Type.NativeGesture):
            return False
        if not _active():
            return False
        if t == QEvent.Type.NativeGesture:
            # Mac: ถ่างนิ้วส่งเข้าหน้าต่าง (ไม่ใช่ตัวเว็บ) → ดูว่านิ้วอยู่เหนือหน้าการ์ดไหม
            return False      # ถ่างนิ้ว → ปล่อยให้ถึงหน้าเว็บ แล้วจับใน JS (ctrl+wheel) ด้านล่าง
        if not _in_web(obj):
            return False
        if ev.modifiers() & Qt.KeyboardModifier.ControlModifier:
            dy = ev.angleDelta().y()
            if dy:
                _set(round(mw.web.zoomFactor() + (0.1 if dy > 0 else -0.1), 2))
            return True
        return False


def _over_web():
    try:
        from aqt.qt import QCursor
        if not mw.isActiveWindow():
            return False
        return mw.web.rect().contains(mw.web.mapFromGlobal(QCursor.pos()))
    except Exception:
        return False


def _in_web(obj):
    w = obj
    while w is not None:
        if w is mw.web:
            return True
        try:
            w = w.parent()
        except Exception:
            return False
    return False


def _on_state(new, old):
    if not on("zoom_keep") or getattr(mw, "web", None) is None:
        return
    _patch_web()
    if new == "review" and old != "review":
        _state["other"] = mw.web.zoomFactor()
        _orig_set(_saved())
    elif old == "review" and new != "review" and _state["other"] is not None:
        _orig_set(_state["other"])


# ---- ถ่างนิ้ว (แทร็กแพด): เบราว์เซอร์ส่งเป็น ctrl+wheel ให้หน้าเว็บ → กันซูมชั่วคราวของเบราว์เซอร์
#      แล้วซูมด้วย CSS เอง (ไม่โดนรีเซ็ตตอนเปลี่ยนการ์ด / เปิดเฉลย) + จำค่าไว้
PCFG = "review_pinch"

_PINCH_JS = r"""
(function(z){
  var de = document.documentElement;
  window.__ckZ = z; de.style.zoom = (z === 1 ? '' : z);
  if (window.__ckPinch) return;
  window.__ckPinch = 1;
  var tm = null;
  window.addEventListener('wheel', function(e){
    if (!e.ctrlKey) return;
    e.preventDefault();
    var nz = window.__ckZ * Math.exp(-e.deltaY / 100);
    nz = Math.max(0.5, Math.min(3, nz));
    window.__ckZ = nz; de.style.zoom = nz;
    clearTimeout(tm);
    tm = setTimeout(function(){ pycmd('ckpinch:' + nz.toFixed(3)); }, 250);
  }, {passive: false, capture: true});
})(%s);
"""


def _pinch():
    try:
        return max(0.5, min(3.0, float(cfg().get(PCFG, 1.0))))
    except (TypeError, ValueError):
        return 1.0


def _apply_pinch(z=None):
    if not _active():
        return
    try:
        mw.web.eval(_PINCH_JS % ("%.3f" % (_pinch() if z is None else z)))
    except Exception:
        pass


def _on_msg(handled, message, context):
    if not isinstance(message, str) or not message.startswith("ckpinch:"):
        return handled
    try:
        z = max(0.5, min(3.0, float(message[8:])))
        c = cfg()
        c[PCFG] = round(z, 3)
        mw.addonManager.writeConfig(ADDON, c)
    except Exception:
        pass
    return (True, None)


def _on_card(*_a):
    _apply()
    _apply_pinch()
    QTimer.singleShot(50, _apply)                      # เผื่อหน้าถูกวาดใหม่แล้วรีเซ็ต


_filter = _Filter()


def _init():
    QApplication.instance().installEventFilter(_filter)
    _patch_web()


gui_hooks.main_window_did_init.append(_init)
gui_hooks.state_did_change.append(_on_state)
gui_hooks.reviewer_did_show_question.append(_on_card)
gui_hooks.reviewer_did_show_answer.append(_on_card)
gui_hooks.webview_did_receive_js_message.append(_on_msg)
