// อ่าน ?prompt= ได้ทุกหน้าของ Gemini (/app, /app/<แชท>, /gem/<Gem>) → เติมลงช่องพิมพ์ → กดส่ง (ปิดได้ที่ไอคอน)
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

  var EDITOR = ['rich-textarea .ql-editor[contenteditable="true"]', '.ql-editor[contenteditable="true"]',
                'div[contenteditable="true"][role="textbox"]'];
  var SEND = ['button.send-button', 'button[data-test-id="send-button"]', 'button[aria-label*="Send"]',
              'button[aria-label*="ส่ง"]', 'button[mattooltip*="Send"]'];
  function find(list) {
    for (var i = 0; i < list.length; i++) { var e = document.querySelector(list[i]); if (e) return e; }
    return null;
  }
  function norm(s) { return (s || '').replace(/\s+/g, ' ').trim(); }

  function fill(ed) {
    if (norm(ed.innerText) === norm(text)) return true;          // มีส่วนเสริมอื่นเติมไว้แล้ว
    ed.focus();
    var ok = false;
    try { document.execCommand('selectAll', false, null); ok = document.execCommand('insertText', false, text); } catch (e) {}
    if (!ok || norm(ed.innerText) !== norm(text)) {
      ed.innerHTML = '';
      text.split('\n').forEach(function (line) {
        var pEl = document.createElement('p');
        if (line) pEl.textContent = line; else pEl.appendChild(document.createElement('br'));
        ed.appendChild(pEl);
      });
      ed.dispatchEvent(new InputEvent('input', {bubbles: true}));
    }
    return true;
  }

  function send(tries) {
    var b = find(SEND);
    if (b && !b.disabled && b.getAttribute('aria-disabled') !== 'true') { b.click(); return; }
    if (tries > 0) setTimeout(function () { send(tries - 1); }, 250);
  }

  var t0 = Date.now();
  (function wait() {
    var ed = find(EDITOR);
    if (ed) {
      sessionStorage.removeItem(KEY);
      setTimeout(function () {                                   // รอหน้าโหลดแชทเดิมให้เสร็จก่อน
        fill(ed);
        try {
          chrome.storage.local.get({autoSend: true}, function (o) { if (o.autoSend) setTimeout(function () { send(40); }, 300); });
        } catch (e) { setTimeout(function () { send(40); }, 300); }
      }, 600);
      return;
    }
    if (Date.now() - t0 < 30000) setTimeout(wait, 200);
  })();
})();
