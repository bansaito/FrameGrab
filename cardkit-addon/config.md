**extensions** – นามสกุลไฟล์ที่จะดักจับเมื่อลากมาวาง (เพิ่ม ".apkg" ได้ถ้าต้องการ)

**show_tooltip** – แสดงข้อความสั้น ๆ ตอนเริ่มนำเข้า (true/false)

**preview_enabled** – เปิดแผงพรีวิวการ์ดในหน้า Add ไว้ตั้งแต่เริ่ม (true/false)

---

**การ์ดหลายข้อ** (เปิด/ปิดง่ายกว่าจากเมนู "🃏 CardKit" ถัดจาก Help)

**mqa_inline** – เฉลยใต้แต่ละข้อ กดเลข 1–9, 0 เพื่อเปิด

**mqa_inline_stealth** – (ย่อยของข้อบน) ไม่แสดงปุ่มจาง ๆ ตอนเปิดการ์ด ปุ่มโผล่เฉพาะตอนชี้เมาส์

**mqa_inline_hidebtn** – (ย่อยของ mqa_inline) ไม่แสดงปุ่มเฉลยเลย เปิดด้วยคลิกตัวเลือกหรือกดเลข

**mqa_inline_accordion** – (ย่อยของ mqa_inline) เปิดเฉลยใหม่แล้วปิดเฉลยเก่าอัตโนมัติ

**mqa_click_choice** – คลิก ก./ข./ค./ง. เพื่อตอบ แล้วเปิดเฉลยพร้อมบอกถูก/ผิด

**mqa_choice_noframe** – (ย่อยของ mqa_click_choice) ไม่มีกรอบสี เหลือแค่ ✅ ❌ ต่อท้ายตัวเลือก

**mqa_compact_answer** – ย่อกล่องเฉลยเหลือบรรทัดคำตอบ คำอธิบายพับไว้ใต้ "▸ อ่านคำอธิบาย"

**mqa_split_tool** – ปุ่ม/เมนูแยกเป็นข้อละใบ

**mqa_question_regex / mqa_answer_regex / mqa_heading_regex** – รูปแบบ (regex) ที่ใช้หาโจทย์ เฉลย และหัวข้อ เว้นว่างไว้ = ใช้ค่าเริ่มต้น
(โจทย์ "ข้อ 82 …", เฉลย "✅ ข้อ 82 ตอบ …" หรือ "เฉลยข้อ 82", หัวข้อ "🟢 T8: …")

---

**rounds_groups** – ชุด deck สำหรับ "ท่องเป็นรอบ" (ตั้งค่าง่ายกว่าที่เมนู 📚 Rounds → ตั้งค่าชุดท่อง…)
แต่ละชุด: name, decks = [{did, base, step}] สูงสุด 3 deck
"อีก 1 รอบ" ปรับช่อง Preset (ค้างไว้จนกด ↺ เริ่มชุดใหม่ บนคอม)

**rounds_show_remaining** – แสดงจำนวนการ์ดที่เหลือของแต่ละ deck บนปุ่ม "อีก 1 รอบ" (true/false)

**rounds_use_today_only** – true = ปรับช่อง Today only แทน (กลับเป็นค่าเริ่มต้นเองตี 4 ทุกเครื่อง) · false = ปรับ Preset และรีเซ็ตเอง

**menu_hover_open** – ชี้เมาส์ที่เมนู 🃏 CardKit / 📚 Rounds แล้วเปิดเลย ไม่ต้องคลิก (true/false)

**rounds_current_first** – เมนู 📚 Rounds: ชุดของ deck ที่เลือกอยู่ขึ้นบนสุด ที่เหลือเรียงตามที่ลากจัดไว้ (true/false)

**rounds_browse_new** – ชี้ไอคอนแว่นขยายแล้วบอกจำนวน new ที่ท่องได้วันนี้ด้วย (false = บอกแค่ due)

**rounds_bubble** – ปุ่มลอยวงกลมแบบแอปมือถือ (หน้ารายการ deck / หน้าก่อนท่อง) คลิก = เมนู ➕ ↶ ↺ 👁 · ลากย้ายได้ (true/false)

**rounds_bubble_edge** – ปุ่มลอยชิดขอบหน้าต่าง ซ่อนครึ่งหนึ่งเมื่อไม่ได้ใช้ ชี้เมาส์แล้วเลื่อนออกมา (true/false)

**keep_scroll_after_edit** – ระหว่างท่อง แก้การ์ด (Edit) ย้ายข้อ ย้าย deck หรือ undo เสร็จแล้ว หน้าการ์ดอยู่ตำแหน่งเดิม ไม่เด้งขึ้นบนสุด (true/false)

**edit_open_at_reading** – ระหว่างท่อง กด Edit หน้าต่างแก้ไขเลื่อนไปตรงข้อความที่อ่านค้างอยู่ ไม่เริ่มบนสุด (true/false)

**mouse_back_button** – ปุ่มเมาส์ข้าง (Back) = ย้อนกลับ: ปิดเมนู/หน้าต่างย่อย ถ้าอยู่หน้าหลักกลับหน้า Decks (true/false)

**mouse_middle_quote** – คลิกปุ่มเมาส์กลางตอนพิมพ์ = ใส่ " ตรงเคอร์เซอร์ (true/false)


**shift_quote_any_layout** – กด Shift+' หรือ Shift+W ได้ " เสมอ ไม่ว่าแป้นเป็นภาษาอะไร (Shift+W จะไม่ได้ W ใหญ่) (true/false)

**mouse_quote_extra** – ปุ่มอื่นที่สอนไว้ให้พิมพ์ " ด้วย (เช่นปุ่ม DPI) ตั้งผ่านเมนู CardKit → สอนปุ่มพิมพ์ " (ล้างได้ด้วย [])

**deck_picker_tree** – หน้าต่าง Choose Deck และเมนู Deck ในหน้า Import แสดงเป็นต้นไม้ พับ/กาง deck ย่อยได้ (คลิก ▸ หรือกด → ←) · พิมพ์ค้นหา = ชื่อเต็มแบบเดิม (true/false)

**deck_picker_open** – (จำเอง) deck ที่กางไว้ในหน้าต่าง Choose Deck

**mac_keep_menubar** – (Mac) ถ้าแถบเมนูบนสุดหายเหลือแค่ Anki / Edit จะคืนโฟกัสให้หน้าต่างหลักเอง (true/false)

**mac_emoji_picker_fix** – (Mac) อีโมจิจากแผง Ctrl+Cmd+Space ลงช่องแก้การ์ดได้ (true/false)

**decks_keep_scroll** – หน้า Decks จำตำแหน่งเลื่อนเดิมระหว่างเปิด Anki (กลับมาจากการท่อง / กด ➕ แล้วไม่เด้งขึ้นบนสุด) (true/false)

**shortcuts** – คีย์ลัดที่ตั้งเอง (แก้ง่ายกว่าที่ CardKit → ตั้งค่า → ⌨ ตั้งคีย์ลัด…)

**word_card_split** – การ์ดคำศัพท์ "🏆 Deed : ความหมาย…" (ช่องหลังว่าง) แยกเป็นหน้า Deed / หลัง 🏆 : ความหมาย… ให้อัตโนมัติ (true/false)

**word_split_front_tail** – สิ่งที่ต่อท้ายคำศัพท์ในด้านหน้า (ค่าเริ่มต้น: บรรทัดว่าง + "ภาพ+syn")

**word_split_pad_lines** – จำนวนบรรทัดว่างท้ายคำสุดท้าย ทั้งด้านหน้าและด้านหลัง (ค่าเริ่มต้น 8)

**decks_hide_empty** – หน้า Decks ซ่อน deck ที่ไม่มีการ์ดวันนี้ (มีปุ่ม "แสดงทั้งหมด" ท้ายตาราง) (true/false)

**exam_clean** – การ์ดข้อสอบไม่รก: เหลือแค่ ข้อ N + เฉลย (true/false)

**set_due_easy_keys** – หน้าทวน: Shift+D / L = Set Due Date (true/false)

**set_due_thai_digits** – Set Due Date: พิมพ์แป้นไทยก็ได้ตัวเลข (true/false)

**move_gap_8_lines** – ย้ายข้อแล้ว ข้อที่เหลือเว้น 8 บรรทัดระหว่างกัน (true/false)

**csv_import_last_deck** – Import CSV: เริ่มที่ deck ที่ import ล่าสุด (true/false)

**thai_anki_shortcuts** – คีย์ลัดของ Anki (D, A, B …) ใช้ได้แม้แป้นเป็นไทย (true/false)

**add_alt_enter** – หน้า Add: Alt+Enter = Add (Mac: ⌥/control+Enter ด้วย) (true/false)

**right_click_row_drag** – เมนูคลิกขวา: ลากเลขบรรทัดเพื่อย้าย (true/false)

**right_click_shared_prompt** – เมนูคลิกขวา: คลุมดำประโยคซ้ำแล้วแก้ทุกแถวพร้อมกัน (true/false)

**right_click_row_backspace** – เมนูคลิกขวา: เลือกแถวแล้วกด Backspace/Delete = ลบ (true/false)

**right_click_row_menu** – เมนูคลิกขวา: คลิกขวาที่แถว = ลบ / เอาคืน (true/false)

**reset_by_preset** – ↺ เริ่มใหม่ = ค่าพรีเซ็ตที่ใช้อยู่ (1·1·1 → 1·1·1) (true/false)

**coffee_p_key** – กด P = พัก 10 นาที / เลิกพัก (true/false)

**coffee_ring** – วงแหวนนับถอยหลังข้างชิป ☕ (true/false)

**menu_hover_keys** – เมนูปุ่มลอย: ชี้ปุ่มแล้วขึ้นคีย์ลัดจาง ๆ (true/false)

**menu_key_row** – เมนูปุ่มลอย: แถบคีย์ลัดรวมจาง ๆ ด้านล่าง (true/false)

**coffee_key_hint** – แสดงคีย์ลัดจาง ๆ ข้างชิป ☕ (true/false)

**step_presets** – ปุ่มลอย: ชิปพรีเซ็ตเพิ่มครั้งละใต้ ➕ อีก 1 รอบ (T = วนสลับ) (true/false) · **rounds_step_presets** = รายการพรีเซ็ต เช่น [[1,1,1],[2,1,1]]

**plus_hint** – ชี้ปุ่ม ➕ อีก 1 รอบ ล่างหน้า deck = โชว์ปุ่มลัดจาง ๆ ทางขวา (true/false)

**auto_ind_row** – ป้ายนับ: เส้นเขียววิ่งรอบแถว deck (true/false)

**auto_ind_bar / auto_ind_bubble / auto_ind_toolbar / auto_ind_pill** – ป้ายนับถอยหลังเข้าท่องเอง: แถบขอบบน / วงแหวนปุ่มลอย / ขีดใต้ Decks / ป้าย ▶ ชื่อ deck (true/false)

**decks_keep_unhidden_empty** – deck ที่ไม่ได้กดซ่อนเอง แสดงเสมอแม้ไม่มีการ์ด (false = ซ่อน deck ที่เป็น 0 ด้วย) (true/false)

**decks_rounds_only** – หน้า Decks แสดงเฉพาะ deck ในชุด Rounds (true/false)

**auto_start_countdown** – เปิด Anki: แถว deck ในชุด Rounds ที่การ์ดเยอะสุดมีเส้นขอบวิ่ง 3 วิ แล้วเข้าท่องเอง · กดอะไรก็ได้ = ยกเลิก (true/false)

**auto_next_deck** – ท่องจบ deck แล้วเข้า deck ถัดไปในชุดเดียวกันเอง (การ์ดเยอะสุดก่อน) จนหมดชุด (true/false)

**decks_hover_hide** – หน้า Decks: ชี้เมาส์มีปุ่ม − จาง ๆ หน้าชื่อ กดซ่อนแถวนั้นและแถวถัดไปทั้งหมด (เหนือกลุ่มที่ต้องท่อง = ซ่อนขึ้นบน) · แถวติดกับที่ซ่อนมีปุ่ม + เปิดคืน (true/false)

**decks_manual_hidden** – (จำเอง) deck ที่กด − ซ่อนไว้

**wrong_answer_move_button** – ตอบผิด (คลิกตัวเลือก) แล้วมีปุ่ม "↪ ย้ายข้อนี้" โผล่ชั่วคราวประมาณ 4 วิ (true/false)

**auto_start_every_time** – นับถอยหลังเข้าท่องทุกครั้งที่อยู่หน้า Decks ไม่ใช่แค่ตอนเปิด Anki (true/false)

**auto_start_seconds** – จำนวนวินาทีที่นับถอยหลัง (ค่าเริ่มต้น 3)

**right_click_web_search** – เลือกข้อความแล้วคลิกขวา มี "🔍 ค้นหา … ในเว็บ" เปิด Google ในเบราว์เซอร์ (true/false)

**auto_start_delay** – รอเฉย ๆ กี่วิก่อนเส้นเขียวเริ่มวิ่ง (ค่าเริ่มต้น 3 · 0 = เริ่มทันที)

**decks_keep_round_set** – หน้า Decks: deck ในชุด Rounds เดียวกันไม่ซ่อน ถ้าในชุดยังมี deck ที่มีการ์ด (true/false)

**toolbar_due_button** – ระหว่างท่อง ชี้เมาส์ขวาของ Sync มีปุ่ม 📅 ตั้งวันทวน (Set Due Date) (true/false)

**context_actions** – บรรทัดในเมนูคลิกขวา [{label, url, prompt, copy}] · {text} = ข้อความที่เลือก · {prompt} = prompt ที่เติมแล้ว (แก้ง่ายกว่าที่ CardKit → แก้เมนูคลิกขวา…)

**auto_start_ignore_mouse_move** – เข้าท่องเอง: ขยับเมาส์ไม่นับว่าแตะ (นับใหม่เฉพาะคลิก/เลื่อน/กดปุ่ม) (true/false)

**review_find_replace** – หน้าทบทวน: ⌘F / Ctrl+F ค้นหาและแทนที่ในการ์ด (แทนที่ = แก้ในโน้ตจริง) (true/false)

**next_question_marker** – การ์ดหลายข้อ: ตอบข้อหนึ่งแล้ว ข้อถัดไปที่ยังไม่ตอบมี 👉 (true/false)

**next_marker_fade** – สัญลักษณ์ข้อถัดไปโผล่ชั่วคราวแล้วจาง (true/false)

**next_question_scroll** – ตอบแล้วเลื่อนหน้าให้เห็นข้อถัดไป (true/false)

**next_marker_symbol** – สัญลักษณ์ข้อถัดไป (ค่าเริ่มต้น 👉)

**set_due_easy_dialog** – หน้าต่าง Set Due Date มี ▲▼ ลูกกลิ้ง และปุ่มลัด 7 14 21 30 60 120 180 (true/false)
