"""
Drop CSV Anywhere + Live Preview
  • drop.py    – ลากไฟล์ CSV/TSV ไปวางที่หน้าต่างไหนของ Anki ก็ได้ เพื่อเปิดหน้า Import
  • preview.py – แผงพรีวิวการ์ดแบบสดในหน้า Add และปุ่มแปลง $...$ เป็น MathJax
  • mqa.py     – การ์ดหลายข้อ: เฉลยใต้แต่ละข้อ, คลิกตอบ, ย้ายข้อ
  • rounds.py  – ท่องเป็นรอบ: เพิ่ม Maximum reviews/day ทีละรอบให้ทั้งชุด deck
  • bubble.py  – ปุ่มลอยวงกลมของ Rounds (แบบแอปมือถือ)
  • mouse.py   – ปุ่มเมาส์กลาง = " , ปุ่มข้าง (Back) = ย้อนกลับ
"""

from aqt import mw

from . import keymap  # noqa: F401  (คีย์ลัดใช้ได้ทั้งแป้นไทย/อังกฤษ)

from . import drop, mqa, preview  # noqa: F401
from . import rounds  # noqa: F401  (โหลดหลัง mqa เพื่อวางเมนูถัดจาก CardKit)
from . import bubble  # noqa: F401  (ปุ่มลอย Rounds แบบมือถือ)
from . import decktree  # noqa: F401  (Choose Deck แบบต้นไม้)
from . import macfix  # noqa: F401  (Mac: กันแถบเมนูหาย)
from . import scrollkeep  # noqa: F401  (หน้า Decks จำตำแหน่งเลื่อน)
from . import zoomkeep  # noqa: F401  (หน้าท่องจำการซูม)
from . import wordsplit  # noqa: F401  (การ์ดคำศัพท์แยกหน้า/หลัง)
from . import setmerge  # noqa: F401  ("ข้อ 5 · ชุดที่ 6 ⏎ ข้อใด" → "ข้อ 5 ใด")
from . import setmerge  # noqa: F401  ("ข้อ 5 · ชุดที่ 6 ⏎ ข้อใด" → "ข้อ 5 ใด")
from . import deckfilter  # noqa: F401  (หน้า Decks ไม่รก)
from . import autostart  # noqa: F401  (นับ 3 วิแล้วท่อง + ท่องจบไป deck ถัดไป)
from . import websearch  # noqa: F401  (คลิกขวา → ค้นหาในเว็บ)
from . import duebtn  # noqa: F401  (ปุ่ม 📅 ตั้งวันทวน บนแถบด้านบน)
from . import findbar  # noqa: F401  (⌘F ค้นหา/แทนที่ในหน้าทบทวน)
from . import mouse  # noqa: F401  (ปุ่มเมาส์กลาง = ", ปุ่มข้าง = ย้อนกลับ)

mw.addonManager.setConfigUpdatedAction(__name__, drop.reload_config)
