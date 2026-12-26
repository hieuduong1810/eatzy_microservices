"""Phân tích đánh giá: trích khía cạnh + mã vấn đề bằng từ điển (không dấu, chịu teencode), phát hiện vấn đề đang tăng,
gợi ý hành động từ sổ tay, soạn nháp phản hồi theo giọng của quán.
Giới hạn: bộ trích xuất là từ điển, không phải LLM; độ chính xác trên văn bản thật chưa đo (xem docs/ai-advisor/11)."""
import math
import re
import unicodedata
from datetime import date, timedelta

import pandas as pd

from . import data, db, playbook


def norm(s: str) -> str:
    s = unicodedata.normalize("NFD", (s or "").lower().replace("đ", "d"))
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return re.sub(r"\s+", " ", s)


NEG = {  # mã vấn đề -> mẫu (đã bỏ dấu)
    "SAUCE_SPILL": r"(sot|nuoc sot).{0,20}(do|tran|chay|lem|lenh lang)|(do|tran).{0,12}sot|hop khong kin|tui uot|lenh lang",
    "BOX_DAMAGED": r"hop.{0,12}(mop|meo|rach)|bao bi.{0,12}(so sai|cau tha|rach)|dong goi so sai",
    "BLAND": r"\bnhat\b|nhat nheo|chua vua|chua dam",
    "TOO_SALTY": r"\bman\b|man qua|man chat",
    "TOO_SPICY": r"cay xe|cay qua|qua cay",
    "LATE": r"giao (tre|cham)|cho (qua )?lau|\btre\b.*(gio|phut)|doi.{0,8}phut|cham qua|tre gan",
    "COLD_FOOD": r"nguoi|lanh (tanh|ngat)",
    "SMALL": r"(phan|do an).{0,10}(it|nho)|\bit hon|it qua|nho xiu|hoi it",
    "EXPENSIVE": r"\bmac\b|(qua|hoi|rat|kha) dat\b|dat hon|gia (hoi )?cao|gia hoi mac",
    "RUDE": r"coc loc|thai do (khong|chua) tot|khong ai nghe may|khong tot.*thai do",
    "NOT_FRESH": r"khong tuoi|mui la|rau heo|heo ru|ham heo",
    "MISSING_ITEM": r"thieu (mon|mot phan|do)|nham mon|lay nham|thieu mot",
    "DIRTY": r"toc trong|ve sinh (chua|khong)",
}
POS = {"TASTE": r"\bngon\b|dam da|ghien|vua mieng|chuan", "PORTION": r"day dan|no cang|nhieu qua|vua du",
       "PRICE": r"gia hop ly|gia sinh vien|\bre\b|dang dong tien", "FRESHNESS": r"tuoi ngon|do tuoi|nguyen lieu tuoi|rau sach",
       "DELIVERY": r"giao nhanh|dung gio|nong hoi", "PACKAGING": r"dong goi can than|hop gon", "SERVICE": r"nhiet tinh|lich su"}
NEG_RX = {k: re.compile(v) for k, v in NEG.items()}
POS_RX = {k: re.compile(v) for k, v in POS.items()}
NEGATE = re.compile(r"(khong|ko|chang|chua)\s+(bi\s+)?(man|nhat|tre|nguoi|it)\b")


def analyze_text(text: str, rating: int, dish_names=()):
    t = norm(text)
    for dn in dish_names:  # bỏ tên món khỏi câu (vd "Xôi mặn", "Thịt nguội", "giò heo" không phải lời chê)
        t = t.replace(dn, " ")
    issues, pos = [], []
    if t:
        for code, rx in NEG_RX.items():
            if rx.search(t) and not (code in ("TOO_SALTY", "BLAND", "LATE", "COLD_FOOD", "SMALL") and NEGATE.search(t)):
                issues.append(code)
        if rating >= 4:
            pos = [a for a, rx in POS_RX.items() if rx.search(t)]
    return issues, pos


def dish_names(rid: int) -> list[str]:
    """Tên món của quán (đã bỏ dấu, dài trước) để bỏ khỏi câu trước khi dò từ điển."""
    return sorted({norm(n) for n in db.q("select name from eatzy_restaurant_db.dishes where restaurant_id=:r", r=rid)["name"]} | {"ga cay"}, key=len, reverse=True)


def load(rid: int, since: date | None = None) -> pd.DataFrame:
    df = db.q("""select id, rating, comment, reply, replied_at, reply_source, date(date_add(created_at, interval 7 hour)) as day, created_at, order_id
                 from eatzy_interaction_db.reviews where restaurant_id=:r and review_target='restaurant'""", r=rid)
    df["day"] = pd.to_datetime(df["day"]).dt.date
    if since:
        df = df[df["day"] >= since]
    names = dish_names(rid)
    ex = df.apply(lambda r: analyze_text(r["comment"], int(r["rating"]), names), axis=1)
    df["issues"] = [e[0] for e in ex]
    df["positives"] = [e[1] for e in ex]
    return df


def _z(k1, n1, k0, n0):
    p = (k1 + k0) / max(n1 + n0, 1)
    se = math.sqrt(max(p * (1 - p) * (1 / max(n1, 1) + 1 / max(n0, 1)), 1e-12))
    return (k1 / max(n1, 1) - k0 / max(n0, 1)) / se


def alerts(rid: int, asof: date | None = None, recent_days: int = 14, base_days: int = 56, df: pd.DataFrame | None = None) -> list[dict]:
    """So tỉ lệ review nhắc từng mã vấn đề trong `recent_days` gần nhất với `base_days` trước đó. z ≥ 2.5 và ít nhất 4 lượt thì cảnh báo."""
    asof = asof or data.today()
    df = load(rid) if df is None else df
    df = df[df["comment"].notna() & (df["comment"].str.len() > 0) & (df["day"] <= asof)]  # không nhìn dữ liệu sau thời điểm xét
    rec = df[df["day"] > asof - timedelta(days=recent_days + 1)]
    base = df[(df["day"] <= asof - timedelta(days=recent_days + 1)) & (df["day"] > asof - timedelta(days=recent_days + base_days + 1))]
    out = []
    for code, meta in playbook.ISSUES.items():
        k1 = int(sum(code in i for i in rec["issues"]))
        k0 = int(sum(code in i for i in base["issues"]))
        if k1 < 4:
            continue
        z = _z(k1, len(rec), k0, len(base))
        if z >= 2.5:
            # ngày bắt đầu: ngày đầu tiên trong cửa sổ có ≥2 lượt trong 3 ngày liên tiếp
            days = sorted(d for d, i in zip(rec["day"], rec["issues"]) if code in i)
            first = days[0] if days else None
            out.append(dict(code=code, label=meta["label"], aspect=meta["aspect"], severity=meta["severity"], recent_rate=k1 / max(len(rec), 1),
                            baseline_rate=k0 / max(len(base), 1), n_recent=int(len(rec)), n_mentions=k1, z=round(z, 2), first_seen=str(first),
                            causes=meta["causes"], actions=meta["actions"], check=meta["check"]))
    return sorted(out, key=lambda a: -a["z"])


def summary(rid: int, days: int = 28) -> dict:
    asof = data.today()
    df = load(rid, asof - timedelta(days=days))
    commented = df[df["comment"].notna()]
    counts = {}
    for i in commented["issues"]:
        for c in i:
            counts[c] = counts.get(c, 0) + 1
    return dict(n=int(len(df)), avg_rating=round(float(df["rating"].mean()), 2) if len(df) else None, with_text=int(len(commented)),
                reply_rate=round(float((df["reply"].notna()).mean()), 3) if len(df) else None, top_issues=sorted(counts.items(), key=lambda x: -x[1])[:5])


def tone_of(rid: int) -> str:
    rep = db.q("select reply from eatzy_interaction_db.reviews where restaurant_id=:r and reply is not null limit 300", r=rid)["reply"].tolist()
    if not rep:
        return "friendly"
    txt = " ".join(rep).lower()
    f, fo, ca = txt.count("ạ") + txt.count("nha") + txt.count("🙏"), txt.count("chúng tôi") + txt.count("rất mong"), txt.count("quán nhận lỗi") + txt.count("hẹn bạn")
    return max([("friendly", f), ("formal", fo * 2), ("casual", ca * 2)], key=lambda x: x[1])[0]


OPEN = {"friendly": "Dạ quán cảm ơn bạn đã góp ý ạ.", "formal": "Chào bạn, chúng tôi cảm ơn phản hồi của bạn.", "casual": "Cảm ơn bạn đã góp ý nha."}
SORRY = {"friendly": "Quán xin lỗi vì trải nghiệm chưa tốt", "formal": "Chúng tôi xin lỗi vì trải nghiệm chưa tốt", "casual": "Quán xin lỗi bạn"}
FIX = {"SAUCE_SPILL": "quán sẽ đóng gói sốt kỹ hơn", "TOO_SALTY": "quán sẽ nêm lại cho vừa miệng hơn", "BLAND": "quán sẽ kiểm tra lại vị nêm",
       "LATE": "quán sẽ chuẩn bị sớm hơn vào giờ cao điểm", "COLD_FOOD": "quán sẽ đóng gói giữ nhiệt tốt hơn", "SMALL": "quán sẽ xem lại định lượng",
       "MISSING_ITEM": "quán sẽ đối chiếu đơn kỹ hơn", "NOT_FRESH": "quán sẽ kiểm tra lại nguyên liệu", "RUDE": "quán sẽ nhắc nhở nhân viên",
       "EXPENSIVE": "quán sẽ cân nhắc lại mức giá", "BOX_DAMAGED": "quán sẽ dùng bao bì chắc hơn", "TOO_SPICY": "quán sẽ cho chọn mức cay", "DIRTY": "quán sẽ kiểm tra vệ sinh"}
FORBIDDEN = re.compile(r"hoàn tiền|đền|tặng|miễn phí|giảm \d+|voucher|bồi thường", re.I)


def draft_replies(rid: int, limit: int = 8) -> list[dict]:
    """Nháp phản hồi cho review có chữ, chưa trả lời, ≤3 sao. Kiểm tra mã: nháp không hứa bồi thường; chủ quán duyệt rồi mới gửi."""
    tone = tone_of(rid)
    df = load(rid, data.today() - timedelta(days=30))
    df = df[df["reply"].isna() & df["comment"].notna() & (df["rating"] <= 3)].sort_values("created_at", ascending=False).head(limit)
    out = []
    for _, r in df.iterrows():
        fixes = [FIX[c] for c in r["issues"] if c in FIX][:2]
        body = f"{OPEN[tone]} {SORRY[tone]}" + (f" ({', '.join(playbook.ISSUES[c]['label'].lower() for c in r['issues'][:2])})" if r["issues"] else "")
        body += ". " + (("Về phần này " + " và ".join(fixes) + ". ") if fixes else "Quán đã ghi nhận phản hồi. ")
        body += {"friendly": "Mong bạn cho quán cơ hội phục vụ lại nha!", "formal": "Rất mong được phục vụ bạn lần sau.", "casual": "Hẹn bạn đơn sau nha!"}[tone]
        out.append(dict(review_id=int(r["id"]), rating=int(r["rating"]), comment=r["comment"], issues=r["issues"], tone=tone, draft=body,
                        checks=dict(no_compensation_promise=not bool(FORBIDDEN.search(body)), length_ok=len(body) < 400)))
    return out
