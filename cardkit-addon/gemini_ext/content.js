// อ่าน ?prompt= ได้ทุกหน้าของ Gemini (/app, /app/<แชท>, /gem/<Gem>) → เติมลงช่องพิมพ์ → กดส่ง (ปิดได้ที่ไอคอน)
// v1.3: ป้ายกำลังทำงาน · รอหน้าโหลดนิ่งก่อน · รวมเป็นบรรทัดเดียว (Enter = ส่ง) · พิมพ์ครั้งเดียว ไม่เบิ้ล · เช็กซ้ำถ้าช่องถูกวาดใหม่ · ส่งครั้งเดียว
(function () {
  var KEY = 'ck_gemini_prompt';
  try {
    var u = new URL(location.href);
    var hp = new URLSearchParams((u.hash || '').replace(/^#/, ''));
    var p = u.searchParams.get('prompt') || u.searchParams.get('ckprompt') || hp.get('ckprompt');
    if (p) {
      sessionStorage.setItem(KEY, p);
      ['prompt', 'ckprompt', 'ckmode', 'ckthink'].forEach(function (k) { u.searchParams.delete(k); });
      var h = hp.has('ckprompt') ? '' : u.hash;    // prompt ยาวมาหลัง # (ลิงก์ยาวเกิน Google ตอบ 400)
      history.replaceState(history.state, '', u.pathname + (u.search || '') + h);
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

  // ขึ้นบรรทัดใหม่ในช่องของ Gemini = กดส่งทันที (ข้อความเลยขาด/เบิ้ล) → รวมเป็นบรรทัดเดียว
  text = text.replace(/\s*\n+\s*/g, ' ').trim();

  function insert(ed) {
    if (has(ed)) return;
    ed.focus();
    try {                                   // ล้างของเดิม แล้วพิมพ์ครั้งเดียว
      var r = document.createRange(); r.selectNodeContents(ed);
      var s = getSelection(); s.removeAllRanges(); s.addRange(r);
      document.execCommand('insertText', false, text);
    } catch (e) {}
  }

  function isSend(b) {                      // ปุ่มส่ง ไม่ใช่ปุ่มหยุด (■)
    var l = ((b.getAttribute('aria-label') || '') + ' ' + (b.className || '')).toLowerCase();
    return !/stop|หยุด/.test(l);
  }

  // ---- ป้ายกำลังทำงาน (ไม่มีตัวหนังสือ): วงแหวนหมุนบนปุ่มส่ง / เส้นวิ่งรอบช่องพิมพ์
  var opt = {autoSend: true, ringSend: true, ringBox: false};
  try { chrome.storage.local.get(opt, function (o) { opt = o; }); } catch (e) {}
  var ui = null, raf = 0;
  function boxOf(ed) {
    var e = ed, w = ed.getBoundingClientRect().width;
    for (var i = 0; i < 8 && e && e !== document.body; i++, e = e.parentElement) {
      var r = e.getBoundingClientRect(), br = parseFloat(getComputedStyle(e).borderTopLeftRadius) || 0;
      if (br >= 12 && r.width >= w && r.height >= 40) return e;
    }
    return ed;
  }
  function showUI() {
    if (ui || !(opt.ringSend || opt.ringBox) || !document.body) return;
    if (!document.getElementById('ck-gx-css')) {
      var st = document.createElement('style'); st.id = 'ck-gx-css';
      st.textContent = '@property --ckga{syntax:"<angle>";inherits:false;initial-value:0deg}'
        + '@keyframes ckgspin{to{--ckga:360deg}}@keyframes ckgrot{to{transform:rotate(360deg)}}'
        + '.ck-gx{position:fixed;pointer-events:none;z-index:2147483647;box-sizing:border-box}'
        + '.ck-gx-box{padding:2px;background:conic-gradient(from var(--ckga),#1D9E75 0 25%,transparent 25%);'
        + 'animation:ckgspin 1.2s linear infinite;-webkit-mask:linear-gradient(#000 0 0) content-box,linear-gradient(#000 0 0);'
        + '-webkit-mask-composite:xor;mask-composite:exclude}'
        + '.ck-gx-btn{border-radius:50%;border:2.5px solid rgba(127,127,127,.25);border-top-color:#1D9E75;animation:ckgrot .8s linear infinite}';
      (document.head || document.documentElement).appendChild(st);
    }
    ui = {box: null, btn: null};
    if (opt.ringBox) { ui.box = document.createElement('div'); ui.box.className = 'ck-gx ck-gx-box'; document.body.appendChild(ui.box); }
    if (opt.ringSend) { ui.btn = document.createElement('div'); ui.btn.className = 'ck-gx ck-gx-btn'; document.body.appendChild(ui.btn); }
    (function place() {
      if (!ui) return;
      var ed = find(EDITOR);
      if (ed) {
        var c = boxOf(ed), r = c.getBoundingClientRect();
        if (ui.box) {
          var s = ui.box.style; s.left = r.left - 3 + 'px'; s.top = r.top - 3 + 'px';
          s.width = r.width + 6 + 'px'; s.height = r.height + 6 + 'px';
          s.borderRadius = (parseFloat(getComputedStyle(c).borderTopLeftRadius) || 16) + 3 + 'px';
        }
        if (ui.btn) {
          var b = find(SEND), br = b ? b.getBoundingClientRect() : null, d = 40, x, y;
          if (br && br.width) { d = Math.max(br.width, br.height) + 6; x = br.left + br.width / 2; y = br.top + br.height / 2; }
          else { x = r.right - 28; y = r.bottom - 28; }
          var t = ui.btn.style; t.width = t.height = d + 'px'; t.left = x - d / 2 + 'px'; t.top = y - d / 2 + 'px';
        }
      }
      raf = requestAnimationFrame(place);
    })();
    setTimeout(hideUI, 45000);
  }
  function hideUI() {
    if (!ui) return;
    cancelAnimationFrame(raf);
    if (ui.box) ui.box.remove();
    if (ui.btn) ui.btn.remove();
    ui = null;
  }

  // ---- พักชั่วคราว: ผู้ใช้กำลังเปิดเมนู (เช่น เปลี่ยนรุ่น / ระดับการคิด) → ยังไม่เติม ไม่ส่ง
  //      ปิดเมนูแล้วรออีก 1 วินาที ค่อยทำต่อ (เปิดเมนูซ้ำได้)
  var lastUser = 0, holdLimit = Date.now() + 120000;
  ['pointerdown', 'keydown'].forEach(function (t) {
    document.addEventListener(t, function (e) { if (e.isTrusted) lastUser = Date.now(); }, true);
  });
  function menuOpen() {
    var els = document.querySelectorAll('.cdk-overlay-container [role="menu"], .cdk-overlay-container [role="menuitem"], '
      + '.cdk-overlay-container [role="menuitemradio"], .mat-mdc-menu-panel');
    for (var i = 0; i < els.length; i++) { var r = els[i].getBoundingClientRect(); if (r.width && r.height) return true; }
    return false;
  }
  function busy() {
    if (Date.now() > holdLimit) return false;                 // กันค้าง: พักได้นานสุด 2 นาที
    return menuOpen() || Date.now() - lastUser < 1000;
  }

  var sent = false;
  function trySend(left) {
    if (sent) return;
    if (busy()) { setTimeout(function () { trySend(left); }, 250); return; }   // พักไว้ ไม่นับรอบ
    var ed = find(EDITOR);
    if (!has(ed)) {                         // ช่องถูกวาดใหม่ ข้อความหาย → เติมใหม่
      if (ed) insert(ed);
      if (left > 0) setTimeout(function () { trySend(left - 1); }, 400);
      else hideUI();
      return;
    }
    var b = find(SEND);
    if (b && isSend(b) && !b.disabled && b.getAttribute('aria-disabled') !== 'true') {
      sent = true; b.click(); setTimeout(hideUI, 300); return;
    }
    if (left > 0) setTimeout(function () { trySend(left - 1); }, 300);
    else hideUI();
  }

  // รอจนช่องพิมพ์โผล่และหน้านิ่ง (ไม่มีอะไรเปลี่ยน 1.2 วินาที) — แชทเดิมโหลดข้อความเก่าเสร็จก่อน
  var t0 = Date.now(), last = Date.now();
  var mo = new MutationObserver(function () { last = Date.now(); });
  function start() {
    try { mo.observe(document.documentElement, {childList: true, subtree: true}); } catch (e) {}
    (function wait() {
      var ed = find(EDITOR), now = Date.now();
      if (ed) showUI();
      if (ed && busy()) { setTimeout(wait, 200); return; }   // ผู้ใช้กำลังเลือกในเมนู → รอก่อน
      if (ed && (now - last > 1200 || now - t0 > 15000)) {
        mo.disconnect();
        insert(ed);
        setTimeout(function () {
          if (opt.autoSend) trySend(30);
          else setTimeout(function () { var e = find(EDITOR); if (!has(e) && e) insert(e); hideUI(); }, 800);
        }, 500);
        return;
      }
      if (now - t0 < 40000) setTimeout(wait, 200); else hideUI();
    })();
  }
  if (document.documentElement) start(); else document.addEventListener('DOMContentLoaded', start);
})();
