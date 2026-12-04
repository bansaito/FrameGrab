"""
หน้า Decks: จำตำแหน่งเลื่อนล่าสุด → กลับมาหน้านี้ (หลังท่อง / กด ➕ ในปุ่มลอย / refresh) อยู่ที่เดิม
จำเฉพาะระหว่างเปิด Anki อยู่ (ปิดแล้วเปิดใหม่ = เริ่มบนสุด)
"""

from aqt import gui_hooks

from .mqa import on

_st = {"y": 0, "did": 0, "off": 0}

# จำ "แถว deck บนสุดที่เห็น + ระยะ" (ไม่ใช่แค่ตัวเลข y) → แถวถูกซ่อน/หน้าวาดใหม่ก็กลับมาตรงเดิม
# จำเฉพาะตอนผู้ใช้เลื่อนเอง (ไม่จำตอนโปรแกรมเลื่อน → ไม่วนกระโดดไปมา)
_JS = r"""
(function(y, did, off){
  function anchor(){
    var rows = document.querySelectorAll('tr[id]');
    for (var i = 0; i < rows.length; i++) {
      var r = rows[i]; if (!r.offsetParent || !/^\d+$/.test(r.id)) continue;
      var b = r.getBoundingClientRect(); if (b.bottom > 0) return [r.id, Math.round(b.top)];
    }
    return [0, 0];
  }
  if (!window.__ckDbSy) {
    window.__ckDbSy = 1;
    var tm = null;
    ['wheel','keydown','mousedown','touchstart'].forEach(function(ev){
      window.addEventListener(ev, function(){ window.__ckDbUser = Date.now(); }, {capture: true, passive: true});
    });
    window.addEventListener('scroll', function(){
      if (!window.__ckDbUser || Date.now() - window.__ckDbUser > 1500) return;   // โปรแกรมเลื่อน → ไม่จำ
      clearTimeout(tm);
      tm = setTimeout(function(){
        var a = anchor();
        pycmd('ck_dbsy:' + Math.round(window.scrollY) + ':' + a[0] + ':' + a[1]);
      }, 200);
    }, {passive: true});
  }
  window.__ckDbUser = 0;
  if (y <= 0 && !did) return;
  var t0 = Date.now();
  function restore(){
    if (window.__ckDbUser > t0) return;                 // ผู้ใช้เลื่อน/กดเองแล้ว → หยุด
    var r = did ? document.getElementById(String(did)) : null, to = y;
    if (r && r.offsetParent) to = window.scrollY + r.getBoundingClientRect().top - off;
    if (Math.abs(window.scrollY - to) > 2) window.scrollTo({top: to, behavior: 'instant'});
  }
  [0, 60, 200, 500, 1000, 1300].forEach(function(t){ setTimeout(restore, t); });
})(%d, %d, %d);
"""


_n = {"r": 0}


def _on_render(deck_browser):
    _n["r"] += 1
    try:
        from .autostart import _log
        _log("หน้า Decks วาดใหม่ #%d" % _n["r"])     # ไว้ดูว่าหน้าถูกวาดซ้ำบ่อยไหม
    except Exception:
        pass
    if not on("deck_scroll"):
        return
    try:
        deck_browser.web.eval(_JS % (int(_st["y"]), int(_st["did"]), int(_st["off"])))
    except Exception:
        pass


def _on_msg(handled, message, context):
    if not isinstance(message, str) or not message.startswith("ck_dbsy:"):
        return handled
    try:
        parts = message[8:].split(":")
        _st["y"] = int(parts[0])
        if len(parts) >= 3:
            _st["did"], _st["off"] = int(parts[1]), int(parts[2])
    except ValueError:
        pass
    return (True, None)


gui_hooks.deck_browser_did_render.append(_on_render)
gui_hooks.webview_did_receive_js_message.append(_on_msg)
