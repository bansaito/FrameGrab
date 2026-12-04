"""
หน้าท่อง: จำการซูมไว้ใช้กับทุกการ์ด (ไม่รีเซ็ตตอนเปลี่ยนการ์ด / ออกแล้วกลับมาท่องใหม่)
ซูมได้ทาง: ถ่างนิ้วบนแทร็กแพด · Ctrl(⌘)+ลูกกลิ้ง · ⌘= / ⌘- (View → Zoom In/Out) · ⌘0 = กลับ 100%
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
            if not (_in_web(obj) or _over_web()):
                return False
            try:
                if ev.gestureType() == Qt.NativeGestureType.ZoomNativeGesture:
                    _set(mw.web.zoomFactor() * (1.0 + ev.value()))
                    return True                         # ไม่ให้ซูมแบบชั่วคราวของเบราว์เซอร์ (หายตอนเปลี่ยนการ์ด)
                if ev.gestureType() == Qt.NativeGestureType.SmartZoomNativeGesture:
                    return True
            except Exception:
                pass
            return False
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


def _on_card(*_a):
    _apply()
    QTimer.singleShot(50, _apply)                      # เผื่อหน้าถูกวาดใหม่แล้วรีเซ็ต


_filter = _Filter()


def _init():
    QApplication.instance().installEventFilter(_filter)
    _patch_web()


gui_hooks.main_window_did_init.append(_init)
gui_hooks.state_did_change.append(_on_state)
gui_hooks.reviewer_did_show_question.append(_on_card)
gui_hooks.reviewer_did_show_answer.append(_on_card)
