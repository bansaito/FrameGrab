// อ่าน ?prompt= ได้ทุกหน้าของ Gemini (/app, /app/<แชท>, /gem/<Gem>) → เติมลงช่องพิมพ์ → กดส่ง (ปิดได้ที่ไอคอน)
// v1.7: เลือกโหมด/ระดับการคิดเร็วขึ้น + log · ป้ายกำลังทำงาน · รอหน้าโหลดนิ่งก่อน · รวมเป็นบรรทัดเดียว (Enter = ส่ง) · พิมพ์ครั้งเดียว ไม่เบิ้ล · เช็กซ้ำถ้าช่องถูกวาดใหม่ · ส่งครั้งเดียว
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
  // v1.8: รองรับเมนูหน้าตาใหม่ "รวดเร็ว / ให้เหตุผล / Pro" ด้วย
  var MODE_RX = {auto: /อัตโนมัติ|\bauto\b/i,
                 general: /ทั่วไป|ทั่วๆ\s*ไป|ทั่ว ๆ\s*ไป|ความช่วยเหลือในเรื่อง|รวดเร็ว|everyday|general|\bfast\b|hydrogen|ไฮโดรเจน|\bflash\b(?!-lite)/i,
                 deep: /เจาะลึก|ให้เหตุผล|เหตุผล|thinking|reason|deep|analy|neon|นีออน/i,
                 code: /โค้ด|\bpro\b|เวอร์ชัน\s*pro|code|complex|carbon|คาร์บอน/i};
  var MODEL_NAME = /อัตโนมัติ|ทั่วไป|รวดเร็ว|ให้เหตุผล|เจาะลึก|โค้ด|\bpro\b|\bfast\b|thinking|\bflash\b|hydrogen|neon|carbon|ไฮโดรเจน|นีออน|คาร์บอน|gemini/i;
  var NOT_PICKER = /รูปภาพ|สร้าง|image|create|canvas|video|วิดีโอ|deep research|เครื่องมือ|tools/i;
  var MODE_IDX = {auto: 0, general: 1, deep: 2, code: 3};
  var THINK_RX = {low: /ต่ำ|low/i, mid: /ปานกลาง|medium|mid/i, high: /สูง|high/i};
  var THINK_IDX = {low: 0, mid: 1, high: 2};
  var THINK_ITEM = /ระดับการคิด|thinking level|think level|reasoning level/i;
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function visible(e) { var r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0; }
  function pickerBtn() {
    var sels = ['[data-test-id="bard-mode-menu-button"]', 'bard-mode-switcher button', 'button[data-test-id*="mode"]',
                'button[data-test-id*="model"]', '.input-area-switch button', 'button.input-area-switch', '.model-picker button'];
    for (var i = 0; i < sels.length; i++) { var e = document.querySelector(sels[i]); if (e && visible(e)) return e; }
    var ed = find(EDITOR); if (!ed) return null;
    var c = ed;
    for (var k = 0; k < 6 && c.parentElement; k++) c = c.parentElement;   // ช่องพิมพ์ทั้งกล่อง
    var bs = c.querySelectorAll('button[aria-haspopup], button[aria-expanded]');
    for (var j = 0; j < bs.length; j++) {                       // ต้องมีชื่อรุ่นบนปุ่มเท่านั้น (กันไปกดชิป "รูปภาพ" / "สร้าง")
      var t = (bs[j].innerText || bs[j].getAttribute('aria-label') || '').trim();
      if (visible(bs[j]) && t && t.length < 40 && MODEL_NAME.test(t) && !NOT_PICKER.test(t)) return bs[j];
    }
    return null;
  }
  function label() { var b = pickerBtn(); return b ? (b.innerText || '').replace(/\s+/g, ' ').trim() : ''; }
  function menuItems() {
    // เฉพาะในกล่องเมนูที่เด้งขึ้น (cdk-overlay) เท่านั้น ไม่แตะปุ่มอื่นในหน้า
    var all = document.querySelectorAll('.cdk-overlay-container [role="menuitem"], .cdk-overlay-container [role="menuitemradio"], '
      + '.cdk-overlay-container [role="option"], .cdk-overlay-container .mat-mdc-menu-item, '
      + '[role="menu"] [role="menuitem"], [role="menu"] [role="menuitemradio"], [role="listbox"] [role="option"]');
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
    return idx >= 0 ? (items[idx] || null) : null;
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
    var items = await openMenu(); if (!items) { log('เปิดเมนูรุ่นไม่ได้ (ไม่เจอปุ่ม)'); return; }
    log('เมนู: ' + items.map(desc).join(' | '));
    var modes = items.filter(function (e) { return !THINK_ITEM.test(e.innerText || ''); });
    var m = pick(modes, MODE_RX[wantMode], -1);                 // ต้องตรงชื่อเท่านั้น ไม่เดาตามลำดับ
    if (m && !disabled(m) && !checked(m)) { log('กดรุ่น ' + desc(m)); press(m); }
    else { log('ไม่กดรุ่น: ' + (m ? desc(m) : 'ไม่เจอ')); esc(); }   // (2) เลือกอยู่แล้ว/ล็อก = ไม่กด
    await sleep(350);
  }
  async function doThink() {
    var items = await openMenu(); if (!items) { log('เปิดเมนูไม่ได้ (การคิด)'); return; }
    var tItem = items.filter(function (e) { return THINK_ITEM.test(e.innerText || ''); })[0];
    log('ปุ่มระดับการคิด: ' + (tItem ? desc(tItem) : 'ไม่เจอ'));
    if (tItem && !disabled(tItem)) {
      var before = menuItems();
      ['mouseenter', 'mouseover'].forEach(function (t) { tItem.dispatchEvent(new MouseEvent(t, {bubbles: true})); });
      tItem.click();
      var sub = [];
      for (var i = 0; i < 15 && !sub.length; i++) {
        await sleep(100);
        sub = menuItems().filter(function (e) { return before.indexOf(e) < 0; });
      }
      log('เมนูย่อย: ' + (sub.length ? sub.map(desc).join(' | ') : 'ไม่ขึ้น'));
      var t = sub.length ? pick(sub, THINK_RX[wantThink], THINK_IDX[wantThink]) : null;
      if (t && !disabled(t) && !checked(t)) { log('กดระดับ ' + desc(t)); press(t); }
      else log('ไม่กดระดับ: ' + (t ? desc(t) : 'ไม่เจอ'));
    }
    await sleep(200);
    if (menuItems().length) esc();
    await sleep(300);
  }
  // ---- บันทึกการทำงานล่าสุด (กดไอคอนส่วนเสริม → คัดลอก log) ไว้ดูว่ากดอะไรไป
  var LOG = [], T0 = Date.now();
  function log(msg) {
    LOG.push(((Date.now() - T0) / 1000).toFixed(1) + 's ' + msg);
    try { chrome.storage.local.set({debugLog: LOG.join('\n')}); } catch (e) {}
  }
  function desc(e) {
    return (e.getAttribute('role') || e.tagName.toLowerCase()) + ' "' + (e.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 50) + '"'
      + (checked(e) ? ' [✓]' : '') + (disabled(e) ? ' [ล็อก]' : '');
  }
  function press(e) {                                             // กดให้เหมือนคนกด (บางเมนูไม่รับ click เปล่า)
    var r = e.getBoundingClientRect(), o = {bubbles: true, cancelable: true, clientX: r.left + r.width / 2,
      clientY: r.top + r.height / 2, view: window};
    e.click();                                                    // คลิกธรรมดา (แบบที่ Send to Gemini ใช้แล้วได้ผล)
  }

  async function chooseMode() {
    try {
      var o = await store({pickMode: true, labelMap: {}});
      var hasMode = !!MODE_RX[wantMode], hasThink = !!THINK_RX[wantThink];
      log('ต้องการ: โหมด=' + (wantMode || '-') + ' การคิด=' + (wantThink || '-') + ' · ป้ายตอนนี้ "' + label() + '"');
      if (o.pickMode === false || (!hasMode && !hasThink)) {
        await waitStable(600, 3000);                              // "ไม่เปลี่ยน": รอส่วนเสริมอื่นทำเสร็จก่อนส่ง
        return;
      }
      await waitStable(700, 4000);                                // (1) รอส่วนเสริมอื่น (เร็วขึ้น)
      log('ป้ายนิ่งแล้ว "' + label() + '"');
      var key = wantMode + '|' + wantThink, map = o.labelMap || {};
      var l0 = label();
      if (l0 && map[key] && l0 === map[key]) { log('ตรงอยู่แล้ว ข้าม'); return; }   // (2)
      if (hasMode) await doMode();
      if (hasThink) await doThink();
      await waitStable(400, 2000);
      var l = label();
      log('เสร็จ ป้าย "' + l + '"');
      if (l && hasMode && map[key] !== l) {                       // จำป้ายของชุดนี้ไว้ ครั้งหน้าข้ามได้เลย
        map[key] = l;
        try { chrome.storage.local.set({labelMap: map}); } catch (e) {}
      }
    } catch (e) { log('ผิดพลาด ' + e); try { esc(); } catch (e2) {} }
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
  var t0 = Date.now(), last = Date.now(), edSeen = 0;      // ช่องพิมพ์โผล่แล้วรอไม่เกิน 2.5 วิ (เดิมรอได้ถึง 15 วิ = ช้า)
  var mo = new MutationObserver(function () { last = Date.now(); });
  function start() {
    try { mo.observe(document.documentElement, {childList: true, subtree: true}); } catch (e) {}
    (function wait() {
      var ed = find(EDITOR), now = Date.now();
      if (ed) { showUI(); if (!edSeen) { edSeen = now; log('เจอช่องพิมพ์'); } }
      if (ed && (now - last > 800 || (edSeen && now - edSeen > 2500))) {
        mo.disconnect();
        log('หน้านิ่งแล้ว เริ่มเลือก');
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
