"""
Import CSV: ช่อง Deck เริ่มที่ deck ที่ import ครั้งล่าสุด
(ไม่ใช่ deck ที่เปิดค้างอยู่) · ไฟล์ที่มีบรรทัด #deck: ของตัวเอง ใช้ตามไฟล์
"""

from aqt import mw

from .mqa import ADDON, cfg, on

KEY = "csv_last_deck_id"


def _file_has_deck(path):
    try:
        with open(path, encoding="utf-8-sig", errors="ignore") as f:
            for _ in range(20):
                line = f.readline()
                if not line.startswith("#"):
                    break
                if line.lower().startswith("#deck"):
                    return True
    except Exception:
        pass
    return False


def _wrap_meta(orig):
    def wrapped():
        out = orig()
        try:
            if not on("csv_last_deck"):
                return out
            from flask import request
            from anki import import_export_pb2 as pb
            req = pb.CsvMetadataRequest()
            req.ParseFromString(request.data)
            if req.HasField("deck_id") or _file_has_deck(req.path):
                return out                       # ผู้ใช้เลือกเองในหน้า / ไฟล์กำหนดเอง
            did = int(cfg().get(KEY) or 0)
            if not did or not mw.col.decks.get(did, default=False):
                return out
            meta = pb.CsvMetadata()
            meta.ParseFromString(out)
            if meta.WhichOneof("deck") in (None, "deck_id"):
                meta.deck_id = did
                return meta.SerializeToString()
        except Exception as e:
            print("[csvdeck]", e)
        return out
    return wrapped


def _wrap_import(orig):
    def wrapped():
        try:
            from flask import request
            from anki import import_export_pb2 as pb
            req = pb.ImportCsvRequest()
            req.ParseFromString(request.data)
            if req.metadata.WhichOneof("deck") == "deck_id" and req.metadata.deck_id:
                c = cfg()
                c[KEY] = int(req.metadata.deck_id)
                mw.addonManager.writeConfig(ADDON, c)
        except Exception as e:
            print("[csvdeck]", e)
        return orig()
    return wrapped


def _install():
    try:
        import aqt.mediasrv as M
        h = M.post_handlers
        if "getCsvMetadata" in h and not getattr(h["getCsvMetadata"], "_ck", False):
            h["getCsvMetadata"] = _wrap_meta(h["getCsvMetadata"])
            h["getCsvMetadata"]._ck = True
        if "importCsv" in h and not getattr(h["importCsv"], "_ck", False):
            h["importCsv"] = _wrap_import(h["importCsv"])
            h["importCsv"]._ck = True
    except Exception as e:
        print("[csvdeck] install", e)


_install()
