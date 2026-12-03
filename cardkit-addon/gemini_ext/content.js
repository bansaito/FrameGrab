// อ่าน ?prompt= ได้ทุกหน้าของ Gemini (/app, /app/<แชท>, /gem/<Gem>) → เติมลงช่องพิมพ์ → กดส่ง (ปิดได้ที่ไอคอน)
// v1.1: รอหน้าโหลดนิ่งก่อน · วางแบบ "paste" ให้ช่องพิมพ์ของ Gemini รับครบทุกบรรทัด · เช็กซ้ำถ้าช่องถูกวาดใหม่ · ส่งครั้งเดียว
(function () {
  var KEY = 'ck_gemini_prompt';
  try {
    var u = new URL(location.href);
    var p = u.searchParams.get('prompt') || u.searchParams.get('ckprompt');
    if (p) {
      sessionStorage.setItem(KEY, p);
      u.searchParams.delete('prompt'); u.searchParams.delete('ckprompt');
      history.replaceState(history.state, '', u.pathname + (u.search || '') + u.hash);
    }
  } catch (e) {}
  var text = sessionStorage.getItem(KEY);
  if (!text) return;
  sessionStorage.removeItem(KEY);

  var EDITOR = ['rich-textarea .ql-editor[contenteditable="true"]', '.ql-editor[contenteditable="true"]',
                'div[contenteditable="true"][role="textbox"]'];
  var SEND = ['button.send-button', 'button[data-test-id="send-button"]', 'button[aria-label*="Send"]',
              'button[aria-label*="ส่ง"]'];
  function find(list) {
    for (var i = 0; i < list.length; i++) {
      var all = document.querySelectorAll(list[i]);
      for (var j = all.length - 1; j >= 0; j--) if (all[j].offsetParent !== null) return all[j];
    }
    return null;
  }
  function norm(s) { return (s || '').replace(/\s+/g, '').trim(); }
  function has(ed) { return ed && norm(ed.innerText).indexOf(norm(text)) >= 0; }

  function insert(ed) {
    ed.focus();
    try {                                   // ล้างของเดิม
      var r = document.createRange(); r.selectNodeContents(ed);
      var s = getSelection(); s.removeAllRanges(); s.addRange(r);
    } catch (e) {}
    try {                                   // วางแบบ paste → ตัวแก้ไขของ Gemini อัปเดตข้อมูลเองครบทุกบรรทัด
      var dt = new DataTransfer(); dt.setData('text/plain', text);
      ed.dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles: true, cancelable: true}));
    } catch (e) {}
    if (has(ed)) return;
    try {                                   // สำรอง: พิมพ์ทีละบรรทัด
      var lines = text.split('\n');
      for (var i = 0; i < lines.length; i++) {
        if (i) document.execCommand('insertParagraph', false, null);
        if (lines[i]) document.execCommand('insertText', false, lines[i]);
      }
    } catch (e) {}
  }

  var sent = false;
  function trySend(left) {
    if (sent) return;
    var ed = find(EDITOR);
    if (!has(ed)) {                         // ช่องถูกวาดใหม่ ข้อความหาย → เติมใหม่
      if (ed) insert(ed);
      if (left > 0) setTimeout(function () { trySend(left - 1); }, 400);
      return;
    }
    var b = find(SEND);
    if (b && !b.disabled && b.getAttribute('aria-disabled') !== 'true') {
      sent = true; b.click(); return;
    }
    if (left > 0) setTimeout(function () { trySend(left - 1); }, 300);
  }

  // รอจนช่องพิมพ์โผล่และหน้านิ่ง (ไม่มีอะไรเปลี่ยน 1.2 วินาที) — แชทเดิมโหลดข้อความเก่าเสร็จก่อน
  var t0 = Date.now(), last = Date.now();
  var mo = new MutationObserver(function () { last = Date.now(); });
  function start() {
    try { mo.observe(document.documentElement, {childList: true, subtree: true}); } catch (e) {}
    (function wait() {
      var ed = find(EDITOR), now = Date.now();
      if (ed && (now - last > 1200 || now - t0 > 15000)) {
        mo.disconnect();
        insert(ed);
        setTimeout(function () {
          var go = function (auto) {
            if (auto) trySend(30);
            else setTimeout(function () { var e = find(EDITOR); if (!has(e) && e) insert(e); }, 800);
          };
          try { chrome.storage.local.get({autoSend: true}, function (o) { go(o.autoSend); }); }
          catch (e) { go(true); }
        }, 500);
        return;
      }
      if (now - t0 < 40000) setTimeout(wait, 200);
    })();
  }
  if (document.documentElement) start(); else document.addEventListener('DOMContentLoaded', start);
})();
