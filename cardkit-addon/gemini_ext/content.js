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
      sessionStorage.setItem(KEY + '_mode', u.searchParams.get('ckmode') || hp.get('ckmode') || '');
      sessionStorage.setItem(KEY + '_think', u.searchParams.get('ckthink') || hp.get('ckthink') || '');
      ['prompt', 'ckprompt', 'ckmode', 'ckthink'].forEach(function (k) { u.searchParams.delete(k); });
      var h = hp.has('ckprompt') ? '' : u.hash;    // prompt ยาวมาหลัง # (ลิงก์ยาวเกิน Google ตอบ 400)
      history.replaceState(history.state, '', u.pathname + (u.search || '') + h);
    }
  } catch (e) {}
  var text = sessionStorage.getItem(KEY);
  if (!text) return;
  sessionStorage.removeItem(KEY);
  var wantMode = sessionStorage.getItem(KEY + '_mode') || '', wantThink = sessionStorage.getItem(KEY + '_think') || '';
  sessionStorage.removeItem(KEY + '_mode'); sessionStorage.removeItem(KEY + '_think');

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
  var opt = {autoSend: true, ringSend: true, ringBox: false, pickModel: true};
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

  // ---- เลือกโมเดล / ระดับการคิด (ค้นเฉพาะในเมนูที่เปิด · ระดับการคิดอยู่ในเมนูย่อย · กดแล้วรอจนปุ่มเปลี่ยนจริง)
  var MODELS = {
    general: ['helium', 'hydrogen', 'flash', 'fast', 'ทั่วๆ ไป', 'ทั่วไป', 'เร็ว'],
    deep: ['neon', 'pro', 'thinking', 'เจาะลึก', 'ให้เหตุผล'],
    code: ['carbon', 'โค้ด', 'ซับซ้อน', 'code'],
    auto: ['อัตโนมัติ', 'auto', 'ปรับตามความต้องการ']
  };
  var LEVELS = {                            // สูงสุด ต้องมาก่อน สูง
    max: ['สูงสุด', 'max', 'maximum'], high: ['สูง', 'high'],
    mid: ['ปานกลาง', 'กลาง', 'medium', 'balanced'], low: ['ต่ำ', 'low', 'minimal'],
    off: ['ปิด', 'off', 'none'], auto: ['อัตโนมัติ', 'auto', 'dynamic']
  };
  function hasWord(t, w) {
    t = t.toLowerCase();
    if (/^[\x20-\x7e]+$/.test(w)) return new RegExp('(^|[^a-z])' + w.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '($|[^a-z])').test(t);
    return w === 'ปิด' ? /(^|[^เ])ปิด/.test(t) : t.indexOf(w) >= 0;
  }
  function lookup(t, table) {
    for (var k in table) if (table[k].some(function (w) { return hasWord(t, w); })) return k;
    return null;
  }
  function txt(el) { return el ? (el.innerText || el.textContent || el.getAttribute('aria-label') || '').trim() : ''; }
  function vis(el) {
    if (!el) return false;
    var st = getComputedStyle(el); if (st.display === 'none' || st.visibility === 'hidden') return false;
    var r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0;
  }
  function locked(el) {
    if (el.disabled || el.getAttribute('aria-disabled') === 'true') return true;
    return Array.prototype.some.call(el.querySelectorAll('mat-icon'), function (i) {
      return (i.getAttribute('fonticon') || i.textContent || '').trim() === 'lock';
    });
  }
  function picker() {
    var sels = ['[data-test-id="bard-mode-menu-button"]', 'bard-mode-switcher button',
                'button[data-test-id*="mode"]', 'button[data-test-id*="model"]', 'button.input-area-switch'];
    for (var i = 0; i < sels.length; i++) { var e = document.querySelector(sels[i]); if (vis(e)) return e; }
    var bs = document.querySelectorAll('button, [role="button"]');
    for (var j = 0; j < bs.length; j++) {
      var b = bs[j]; if (!vis(b) || b.closest('.cdk-overlay-container')) continue;
      var t = txt(b); if (!t || t.length > 60) continue;
      var pop = b.getAttribute('aria-haspopup') || b.getAttribute('aria-expanded') !== null;
      if (pop && (lookup(t, MODELS) || /gemini|thinking|fast/i.test(t))) return b;
    }
    return null;
  }
  function items() {
    return Array.prototype.filter.call(document.querySelectorAll(
      '.cdk-overlay-container :is([role="menuitem"],[role="menuitemradio"],[role="option"],button.mat-mdc-menu-item)'), vis);
  }
  function label() { return txt(picker()).replace(/\s+/g, ' '); }
  function shownLevel() {
    var t = label(), f = lookup(t, LEVELS);
    return f === 'auto' && lookup(t, MODELS) === 'auto' ? null : f;
  }
  var sleep = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };
  async function until(test, ms) {
    var end = Date.now() + ms;
    while (Date.now() < end) { if (test()) return true; await sleep(120); }
    return !!test();
  }
  async function closeMenus() {
    var it = items(); if (!it.length) return;
    it[0].dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape', code: 'Escape', keyCode: 27, bubbles: true}));
    if (await until(function () { return !items().length; }, 500)) return;
    var bd = document.querySelector('.cdk-overlay-backdrop'); if (bd) bd.click();
    await sleep(200);
  }
  async function openMenu() {
    if (items().length) return true;
    var p = picker(); if (!p) return false;
    p.click();
    return until(function () { return items().length > 0; }, 1500);
  }
  var isThinkItem = function (el) { return /ระดับการคิด|thinking level|reasoning/i.test(txt(el)); };
  var modeOk = function () { return !wantMode || lookup(label(), MODELS) === wantMode; };
  var levelDone = false;
  var thinkOk = function () { return !wantThink || levelDone || shownLevel() === wantThink; };
  async function pickMode() {
    if (!(await openMenu())) return 'missing';
    var it = items().filter(function (el) { return !isThinkItem(el) && lookup(txt(el), MODELS) === wantMode; })[0];
    if (!it) return 'missing';
    if (locked(it)) return 'locked';
    it.click(); return 'clicked';
  }
  async function pickThink() {
    if (!(await openMenu())) return 'missing';
    var main = items(), trig = main.filter(isThinkItem)[0];
    if (!trig || locked(trig)) return 'missing';
    trig.dispatchEvent(new MouseEvent('mouseenter', {bubbles: true}));
    trig.dispatchEvent(new MouseEvent('mouseover', {bubbles: true}));
    trig.click();
    var f = function () {                   // เฉพาะเมนูย่อยที่เพิ่งเปิด (ไม่โดน "อัตโนมัติ" ของโมเดล)
      return items().filter(function (el) {
        return main.indexOf(el) < 0 && lookup(txt(el).split('\n')[0], LEVELS) === wantThink;
      })[0];
    };
    if (!(await until(function () { return !!f(); }, 2000))) return 'missing';
    var it = f(); if (locked(it)) return 'locked';
    it.click(); return 'clicked';
  }
  var userTouched = false;
  async function applySettings() {
    if (!opt.pickModel || (!wantMode && !wantThink)) return;
    await until(function () { return !!picker(); }, 5000);
    var wants = [[modeOk, pickMode], [thinkOk, pickThink]];
    for (var round = 0; round < 3; round++) {
      var bad = false;
      for (var i = 0; i < wants.length; i++) {
        if (userTouched || alreadySent()) { await closeMenus(); return; }   // ผู้ใช้เลือกเอง / ส่งไปแล้ว = ไม่แตะ
        var ok = wants[i][0];
        if (ok()) continue;
        var res = await wants[i][1]();
        if (res === 'clicked') {
          await until(function () { return userTouched || ok(); }, 3000);
          if (ok()) continue;
          if (i === 1 && (!shownLevel() || wantThink === 'off' || wantThink === 'auto')) { levelDone = true; continue; }
        }
        bad = true; await closeMenus();
        if (res === 'locked') round = 3;
        break;
      }
      if (!bad) { await sleep(400); if (modeOk() && thinkOk()) break; }   // ค่าต้องนิ่ง (กันส่วนเสริมอื่นสลับกลับ)
    }
    await closeMenus();
  }
  ['pointerdown', 'keydown'].forEach(function (t) {
    document.addEventListener(t, function (e) { if (e.isTrusted && applying) userTouched = true; }, true);
  });
  var applying = false;

  // ส่งไปแล้วหรือยัง (ส่วนเสริมอื่นกดส่งก่อนเรา) → ไม่แตะโมเดล ไม่ส่งซ้ำ หยุดวงแหวน
  var head = norm(text).slice(0, 40);
  function sameQueries() {
    var qs = document.querySelectorAll('user-query'), n = 0;
    for (var i = 0; i < qs.length; i++) if (norm(qs[i].innerText || '').indexOf(head) >= 0) n++;
    return n;
  }
  var baseQ = 0;                            // นับตั้งแต่เปิดหน้า (ยังไม่มีแชทเก่าโผล่)
  function alreadySent() {
    if (sameQueries() > baseQ) return true;
    var b = find(SEND);
    if (b && !isSend(b)) return true;       // ปุ่มกลายเป็น ■ หยุด = กำลังตอบ
    return false;
  }

  var sent = false;
  function trySend(left) {
    if (sent) return;
    if (alreadySent()) { sent = true; hideUI(); return; }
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
        if (alreadySent()) { sent = true; hideUI(); return; }    // ส่วนเสริมอื่นส่งไปแล้ว → ไม่เติมซ้ำ
        insert(ed);
        var go = function () {
          if (opt.autoSend) trySend(30);
          else setTimeout(function () { var e = find(EDITOR); if (!has(e) && e) insert(e); hideUI(); }, 800);
        };
        if (opt.pickModel && (wantMode || wantThink)) {
          // รอส่วนเสริมอื่น (เช่น Superpower) สลับโมเดลเริ่มต้นให้เสร็จก่อน แล้วค่อยตั้งของเรา
          applying = true;
          setTimeout(function () {
            (alreadySent() ? Promise.resolve() : applySettings()).catch(function () {}).then(function () {
              applying = false;
              if (alreadySent()) { sent = true; hideUI(); return; }
              var e = find(EDITOR); if (e && !has(e)) insert(e);
              setTimeout(go, 300);
            });
          }, 1100);
        } else setTimeout(go, 500);
        return;
      }
      if (now - t0 < 40000) setTimeout(wait, 200); else hideUI();
    })();
  }
  if (document.documentElement) start(); else document.addEventListener('DOMContentLoaded', start);
})();
