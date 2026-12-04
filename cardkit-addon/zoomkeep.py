"""
หน้าท่อง: จำการซูมไว้ใช้กับทุกการ์ด (เขียนใหม่ v3 — ระบบซูมเดียว ไม่แย่งกัน)
  • ถ่างนิ้วบนแทร็กแพด / Ctrl(⌘)+ลูกกลิ้ง / ⌘= ⌘-  → ซูมทีละขั้น 10% (ไม่กระตุก)
  • ⌘0 = กลับ 100%
  • จำค่าไว้ · ใช้ทั้งหน้าโจทย์และหน้าเฉลย · ปิดเปิด Anki ใหม่ก็ยังอยู่
  • ตอนซูม ตรึงจุดกลางจอไว้ ข้อที่อ่านอยู่ไม่หลุดจอ
  • กันซูมชั่วคราวของเบราว์เซอร์ทั้งหมด (ที่ทำให้เด้งกลับ/สลับขนาด)
หน้าอื่น (Decks / Overview) ใช้ขนาดของตัวเอง · ถ่างนิ้วที่หน้าพวกนี้ = ไม่ทำอะไร (กันหน้าเพี้ยน)
"""

import time

from aqt import gui_hooks, mw
from aqt.qt import QApplication, QCursor, QEvent, QObject, Qt

from .mqa import ADDON, cfg, on

CFG = "review_zoom"
STEP = 0.1
PINCH_STEP = 0.07          # ถ่างนิ้วสะสมเท่านี้ = 1 ขั้น
_MIN, _MAX = 0.5, 3.0
_st = {"other": None, "patched": False, "acc": 0.0, "last": 0.0}


def _saved():
    try:
        return max(_MIN, min(_MAX, float(cfg().get(CFG, 1.0))))
    except (TypeError, ValueError):
        return 1.0


def _save(z):
    c = cfg()
    c[CFG] = round(z, 2)
    c.pop("review_pinch", None)          # ของรุ่นก่อน (ซูม CSS) เลิกใช้แล้ว
    try:
        mw.addonManager.writeConfig(ADDON, c)
    except Exception:
        pass


def _active():
    return on("zoom_keep") and mw.state == "review" and getattr(mw, "web", None) is not None


def _qt_set(z):
    try:
        type(mw.web).setZoomFactor(mw.web, z)          # ตัวจริงของ Qt (ข้ามตัวที่ห่อไว้)
    except Exception:
        pass


# ตรึงจุดกลางจอ: จำสัดส่วนก่อนซูม → เลื่อนกลับหลังซูม
_ANCHOR_JS = r"""
(function(){
  var h = document.documentElement.scrollHeight || 1;
  var r = (window.scrollY + window.innerHeight / 2) / h;
  setTimeout(function(){
    var h2 = document.documentElement.scrollHeight || 1;
    window.scrollTo({top: r * h2 - window.innerHeight / 2, behavior: 'instant'});
  }, 30);
})();
"""


def _zoom_to(z):
    z = round(max(_MIN, min(_MAX, z)), 2)
    if abs(z - mw.web.zoomFactor()) < 0.001:
        return
    try:
        mw.web.page().runJavaScript(_ANCHOR_JS)
    except Exception:
        pass
    _qt_set(z)
    _save(z)


def _step(sign):
    _zoom_to(round(mw.web.zoomFactor() / STEP) * STEP + sign * STEP)


def _apply():
    if _active():
        try:
            mw.web.eval("document.documentElement.style.zoom='';")   # ล้างซูม CSS ของรุ่นก่อน
        except Exception:
            pass
        if abs(mw.web.zoomFactor() - _saved()) > 0.001:
            _qt_set(_saved())


def _patch_web():
    """⌘= / ⌘- / ⌘0 ของ Anki (View → Zoom) ระหว่างท่อง → ใช้ระบบเดียวกัน + จำไว้"""
    if _st["patched"] or getattr(mw, "web", None) is None:
        return
    _st["patched"] = True

    def set_zoom(z):
        if _active():
            _zoom_to(z)
        else:
            _qt_set(z)

    mw.web.setZoomFactor = set_zoom


def _over_web(obj):
    w = obj
    while w is not None:
        if w is mw.web:
            return True
        try:
            w = w.parent()
        except Exception:
            break
    try:
        return mw.isActiveWindow() and mw.web.rect().contains(mw.web.mapFromGlobal(QCursor.pos()))
    except Exception:
        return False


class _Filter(QObject):
    def eventFilter(self, obj, ev):
        t = ev.type()
        if t == QEvent.Type.NativeGesture:
            if not on("zoom_keep") or getattr(mw, "web", None) is None or not _over_web(obj):
                return False
            if not _active():
                return True                              # หน้า Decks / Overview: กันซูมชั่วคราวของเบราว์เซอร์ (หน้าเพี้ยน/เลื่อนข้าง)
            g = ev.gestureType()
            if g == Qt.NativeGestureType.ZoomNativeGesture:
                _st["acc"] += ev.value()
                now = time.monotonic()
                if abs(_st["acc"]) >= PINCH_STEP and now - _st["last"] > 0.06:
                    _step(1 if _st["acc"] > 0 else -1)
                    _st["acc"] = 0.0
                    _st["last"] = now
                return True
            if g in (Qt.NativeGestureType.BeginNativeGesture, Qt.NativeGestureType.EndNativeGesture):
                _st["acc"] = 0.0
                return True
            if g == Qt.NativeGestureType.SmartZoomNativeGesture:
                return True                              # แตะสองนิ้วสองที: ไม่ซูม
            return False
        if t == QEvent.Type.Wheel and ev.modifiers() & Qt.KeyboardModifier.ControlModifier:
            if not _active() or not _over_web(obj):
                return False
            dy = ev.angleDelta().y()
            now = time.monotonic()
            if dy and now - _st["last"] > 0.08:
                _step(1 if dy > 0 else -1)
                _st["last"] = now
            return True
        return False


def _on_state(new, old):
    if not on("zoom_keep") or getattr(mw, "web", None) is None:
        return
    _patch_web()
    if new == "review" and old != "review":
        _st["other"] = mw.web.zoomFactor()
        _qt_set(_saved())
    elif old == "review" and new != "review" and _st["other"] is not None:
        _qt_set(_st["other"])


def _on_card(*_a):
    _apply()


_filter = _Filter()


def _init():
    QApplication.instance().installEventFilter(_filter)
    _patch_web()


gui_hooks.main_window_did_init.append(_init)
gui_hooks.state_did_change.append(_on_state)
gui_hooks.reviewer_did_show_question.append(_on_card)
gui_hooks.reviewer_did_show_answer.append(_on_card)
