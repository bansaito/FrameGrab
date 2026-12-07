// อ่าน ?prompt= ได้ทุกหน้าของ Gemini (/app, /app/<แชท>, /gem/<Gem>) → เติมลงช่องพิมพ์ → กดส่ง (ปิดได้ที่ไอคอน)
// v1.6: เลือกโหมด/ระดับการคิด (ไม่ชน Superpower) · ป้ายกำลังทำงาน · รอหน้าโหลดนิ่งก่อน · รวมเป็นบรรทัดเดียว (Enter = ส่ง) · พิมพ์ครั้งเดียว ไม่เบิ้ล · เช็กซ้ำถ้าช่องถูกวาดใหม่ · ส่งครั้งเดียว
(function () {
  var KEY = 'ck_gemini_prompt';
  try {
    var u = new URL(location.href);
    var p = u.searchParams.get('prompt') || u.searchParams.get('ckprompt');
    if (p) {
      sessionStorage.setItem(KEY, p);
      sessionStorage.setItem(KEY + '_mode', u.searchParams.get('ckmode') || '');
      sessionStorage.setItem(KEY + '_think', u.searchParams.get('ckthink') || '');
      ['prompt', 'ckprompt', 'ckmode', 'ckthink'].forEach(function (k) { u.searchParams.delete(k); });
      history.replaceState(history.state, '', u.pathname + (u.search || '') + u.hash);
    }
  } catch (e) {}
  var text = sessionStorage.getItem(KEY);
  if (!text) return;
  var wantMode = sessionStorage.getItem(KEY + '_mode') || '', wantThink = sessionStorage.getItem(KEY + '_think') || '';
  sessionStorage.removeItem(KEY); sessionStorage.removeItem(KEY + '_mode'); sessionStorage.removeItem(KEY + '_think');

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

  // ---- เลือกโหมด / ระดับการคิด ในเมนูของ Gemini (ปิดได้ที่ไอคอน · เลือกไม่ติด = ใช้โหมดเดิม ส่งต่อ)
  // v1.6: (1) รอส่วนเสริมอื่น เช่น Superpower for Gemini สลับรุ่นเสร็จก่อน (ป้ายบนปุ่มรุ่นนิ่ง + ไม่มีเมนูเปิด)
  //       (2) ตรงอยู่แล้ว = ไม่กด  (3) เลือกเสร็จเช็กป้ายซ้ำ ไม่ตรงลองใหม่ 1 ครั้ง
  var MODE_RX = {auto: /อัตโนมัติ|auto/i, general: /ทั่วไป|everyday|general|fast|hydrogen|\bflash\b(?!-lite)/i,
                 deep: /เจาะลึก|deep|reason|analy|neon|\bpro\b/i, code: /โค้ด|code|complex|carbon/i};
  var MODE_IDX = {auto: 0, general: 1, deep: 2, code: 3};
  var THINK_RX = {low: /ต่ำ|low/i, mid: /ปานกลาง|medium|mid/i, high: /สูง|high/i};
  var THINK_IDX = {low: 0, mid: 1, high: 2};
  var THINK_ITEM = /ระดับการคิด|thinking|think/i;
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function visible(e) { var r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0; }
  function pickerBtn() {
    var sels = ['[data-test-id="bard-mode-menu-button"]', 'bard-mode-switcher button', '.model-picker button',
                'button.input-area-switch'];
    for (var i = 0; i < sels.length; i++) { var e = document.querySelector(sels[i]); if (e && visible(e)) return e; }
    var ed = find(EDITOR); if (!ed) return null;
    var c = ed;
    for (var k = 0; k < 6 && c.parentElement; k++) c = c.parentElement;   // ช่องพิมพ์ทั้งกล่อง
    var bs = c.querySelectorAll('button[aria-haspopup], button[aria-expanded]');
    for (var j = 0; j < bs.length; j++) if (visible(bs[j]) && norm(bs[j].innerText)) return bs[j];
    return null;
  }
  function label() { var b = pickerBtn(); return b ? (b.innerText || '').replace(/\s+/g, ' ').trim() : ''; }
  function menuItems() {
    var all = document.querySelectorAll('[role="menuitem"], [role="menuitemradio"], .mat-mdc-menu-item');
    var out = [];
    for (var i = 0; i < all.length; i++) if (visible(all[i]) && out.indexOf(all[i]) < 0) out.push(all[i]);
    return out;
  }
  function disabled(e) {
    if (e.disabled || e.getAttribute('aria-disabled') === 'true' || /disabled|locked/.test(e.className || '')) return true;
    var ic = e.querySelectorAll('mat-icon');                      // รุ่นที่ล็อก: มีไอคอนกุญแจ
    for (var i = 0; i < ic.length; i++) {
      var n = (ic[i].getAttribute('fonticon') || ic[i].getAttribute('data-mat-icon-name') || ic[i].textContent || '').trim();
      if (n === 'lock') return true;
    }
    return false;
  }
  function checked(e) {                                           // ตัวที่เลือกอยู่แล้ว (มีเครื่องหมายถูก)
    if (e.getAttribute('aria-checked') === 'true' || e.getAttribute('aria-selected') === 'true') return true;
    if (/\b(selected|is-selected|active|checked)\b/.test(e.className || '')) return true;
    var ic = e.querySelectorAll('mat-icon');
    for (var i = 0; i < ic.length; i++) {
      var n = (ic[i].getAttribute('fonticon') || ic[i].getAttribute('data-mat-icon-name') || ic[i].textContent || '').trim();
      if (n === 'check' || n === 'done') return true;
    }
    return false;
  }
  function pick(items, rx, idx) {
    for (var i = 0; i < items.length; i++) if (rx.test(items[i].innerText || '')) return items[i];
    return items[idx] || null;
  }
  function esc() { document.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape', code: 'Escape', bubbles: true})); }
  async function waitStable(stableMs, maxMs) {                     // (1) รอป้ายรุ่นนิ่ง + ไม่มีเมนูเปิด
    var t0 = Date.now(), last = label(), since = Date.now();
    while (Date.now() - t0 < maxMs) {
      await sleep(150);
      var l = label();
      if (l !== last || menuItems().length) { last = l; since = Date.now(); continue; }
      if (Date.now() - since >= stableMs) return;
    }
  }
  async function openMenu() {
    if (menuItems().length) { esc(); await sleep(250); }
    var b = pickerBtn(); if (!b) return null;
    b.click();
    for (var i = 0; i < 15; i++) { await sleep(100); var it = menuItems(); if (it.length) return it; }
    return null;
  }
  function store(get) {
    return new Promise(function (r) {
      try { chrome.storage.local.get(get, function (o) { r(o || get); }); } catch (e) { r(get); }
    });
  }
  async function doMode() {
    var items = await openMenu(); if (!items) return;
    var modes = items.filter(function (e) { return !THINK_ITEM.test(e.innerText || ''); });
    var m = pick(modes, MODE_RX[wantMode], MODE_IDX[wantMode]);
    if (m && !disabled(m) && !checked(m)) m.click(); else esc();   // (2) เลือกอยู่แล้ว/ล็อก = ไม่กด
    await sleep(400);
  }
  async function doThink() {
    var items = await openMenu(); if (!items) return;
    var tItem = items.filter(function (e) { return THINK_ITEM.test(e.innerText || ''); })[0];
    if (tItem && !disabled(tItem)) {
      var before = menuItems();
      ['mouseenter', 'mouseover'].forEach(function (t) { tItem.dispatchEvent(new MouseEvent(t, {bubbles: true})); });
      tItem.click();
      var sub = [];
      for (var i = 0; i < 15 && !sub.length; i++) {
        await sleep(100);
        sub = menuItems().filter(function (e) { return before.indexOf(e) < 0; });
      }
      var t = sub.length ? pick(sub, THINK_RX[wantThink], THINK_IDX[wantThink]) : null;
      if (t && !disabled(t) && !checked(t)) t.click();
    }
    await sleep(200);
    if (menuItems().length) esc();
    await sleep(300);
  }
  async function chooseMode() {
    try {
      var o = await store({pickMode: true, labelMap: {}});
      var hasMode = !!MODE_RX[wantMode], hasThink = !!THINK_RX[wantThink];
      if (o.pickMode === false || (!hasMode && !hasThink)) {
        await waitStable(800, 4000);                              // "ไม่เปลี่ยน": รอส่วนเสริมอื่นทำเสร็จก่อนส่ง
        return;
      }
      await waitStable(1200, 8000);                               // (1)
      var key = wantMode + '|' + wantThink, map = o.labelMap || {};
      function ok() {
        var l = label();
        if (!l) return false;
        if (map[key]) return l === map[key];                      // เคยเลือกชุดนี้แล้ว → รู้ว่าป้ายต้องเป็นแบบไหน
        return !hasMode && hasThink && THINK_RX[wantThink].test(l);
      }
      if (ok()) return;                                           // (2) ตรงอยู่แล้ว ไม่แตะเมนู
      for (var round = 0; round < 2; round++) {                   // (3) ไม่ตรง → ลองใหม่อีก 1 ครั้ง
        if (hasMode) await doMode();
        if (hasThink) await doThink();
        await waitStable(600, 3000);
        var l = label();
        var good = map[key] ? l === map[key] : (!hasThink || THINK_RX[wantThink].test(l));
        if (good) {
          if (l && map[key] !== l) {
            map[key] = l;
            try { chrome.storage.local.set({labelMap: map}); } catch (e) {}
          }
          return;
        }
        if (map[key]) delete map[key];                            // ป้ายที่จำไว้อาจเก่า (Gemini เปลี่ยนชื่อ)
      }
    } catch (e) { try { esc(); } catch (e2) {} }
  }

  var sent = false;
  function trySend(left) {
    if (sent) return;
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
      if (ed && (now - last > 1200 || now - t0 > 15000)) {
        mo.disconnect();
        chooseMode().then(function () {
        ed = find(EDITOR) || ed;
        insert(ed);
        setTimeout(function () {
          if (opt.autoSend) trySend(30);
          else setTimeout(function () { var e = find(EDITOR); if (!has(e) && e) insert(e); hideUI(); }, 800);
        }, 500);
        });
        return;
      }
      if (now - t0 < 40000) setTimeout(wait, 200); else hideUI();
    })();
  }
  if (document.documentElement) start(); else document.addEventListener('DOMContentLoaded', start);
})();
