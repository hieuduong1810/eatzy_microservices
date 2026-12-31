"""Hỏi đáp: định tuyến theo ý định, trả lời từ số liệu có nguồn. Không sinh SQL tự do: mọi truy vấn là mẫu cố định (metrics)."""
from datetime import timedelta

from . import briefing, data, db, english, forecast, hours, inventory, menu, pricing, reviews
from .reviews import norm

DOW = ["Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ nhật"]

METRICS = {
    "revenue": ("Doanh thu (đơn đã giao)", """select coalesce(sum(subtotal-discount_amount),0) as v, count(*) as n from eatzy_order_db.orders
                  where restaurant_id=:r and order_status='DELIVERED' and date(date_add(created_at, interval 7 hour)) between :a and :b"""),
    "orders": ("Số đơn", """select count(*) as v, sum(order_status='REJECTED') as rejected from eatzy_order_db.orders where restaurant_id=:r
                  and date(date_add(created_at, interval 7 hour)) between :a and :b"""),
}


def _n(v) -> str:
    """Số nguyên theo cách viết tiếng Việt (1.234.567), không đụng tới dấu câu xung quanh."""
    return f"{float(v):,.0f}".replace(",", ".")


def metric(name: str, rid: int, days: int):
    b = data.today() - timedelta(days=1)
    a = b - timedelta(days=days - 1)
    label, sql = METRICS[name]
    row = db.q(sql, r=rid, a=a, b=b).iloc[0].to_dict()
    return label, row, f"{a} đến {b}"


def answer(rid: int, name: str, message: str, lang: str = "vi") -> dict:
    if lang == "en":
        return english.answer(answer(rid, name, english.question(message)))
    t = norm(message)
    days = 7 if "tuan" in t else (30 if "thang" in t else (1 if ("hom qua" in t or "hom nay" in t) else 7))
    src = []
    if any(k in t for k in ("ton", "con bao nhieu", "nhap", "het hang", "nguyen lieu", "mua them")):
        plan = inventory.purchasing(rid)["items"]
        hit = [i for i in plan if norm(i["name"]) in t]
        items = hit or [i for i in plan if i["suggest_order_qty"] > 0][:5]
        text = "\n".join(f"- {i['name']}: tồn {_n(i['on_hand'])} {i['unit']}" + ("" if i["days_left"] is None else f", đủ ~{i['days_left']} ngày") + (f", nên đặt {_n(i['suggest_order_qty'])} {i['unit']}" if i["suggest_order_qty"] else "") for i in items) or "Chưa có nguyên liệu cần đặt."
        return dict(answer=text, intent="inventory", data=items, sources=["ingredient_stock", "dish_ingredients", "forecast"])
    if any(k in t for k in ("danh gia", "review", "phan nan", "khach che", "khach khen")):
        al, s = reviews.alerts(rid), reviews.summary(rid)
        text = f"{s['n']} đánh giá 28 ngày qua, trung bình {s['avg_rating']} sao, đã trả lời {s['reply_rate']:.0%}.\n" + (
            "\n".join(f"- {a['label']} đang tăng ({a['recent_rate']:.0%} so với {a['baseline_rate']:.0%} trước đó). Gợi ý: {a['actions'][0]}" for a in al) if al else "Chưa thấy vấn đề nào tăng bất thường.")
        return dict(answer=text, intent="reviews", data=dict(summary=s, alerts=al), sources=["reviews"])
    if t.split()[:1] == ["mai"] or any(k in t for k in ("ngay mai", "du bao", "chuan bi", "lam bao nhieu", "nau bao nhieu")):
        mai = "ngay mai" in t or t.split()[:1] == ["mai"]
        fc = forecast.predict(rid, target=data.today() + timedelta(days=int(mai)))
        top = fc.sort_values("q50", ascending=False).head(6)
        text = f"Dự báo {'ngày mai' if mai else 'hôm nay'} (khoảng 80%):\n" + "\n".join(
            f"- {r['name']}: ~{r['q50']:.0f} phần ({r['q10']:.0f}-{r['q90']:.0f})" + (f", nên chuẩn bị {int(r['recommended_qty'])}" if r["recommended_qty"] == r["recommended_qty"] and r["recommended_qty"] is not None else "") for _, r in top.iterrows())
        return dict(answer=text, intent="forecast", data=top.to_dict("records"), sources=["forecast"])
    if any(k in t for k in ("giam gia", "khuyen mai", "co gian", "tang gia")):
        ideas = pricing.promo_ideas(rid)
        text = "\n".join(f"- Giảm {i['discount_pct']}% {i['name']}: +{i['delta_profit']:,}đ/ngày kỳ vọng (ε={i['epsilon']})".replace(",", ".") for i in ideas) or "Hiện chưa có đề xuất khuyến mãi đủ tin cậy."
        return dict(answer=text, intent="pricing", data=ideas, sources=["elasticity"])
    if any(k in t for k in ("menu", "mon nao", "ban chay", "bo mon", "combo")):
        mm, cb = menu.matrix(rid), menu.combos(rid)
        text = "\n".join(f"- {i['name']}: {i['cls']} ({i['qty']} phần)" for i in mm["items"][:6]) + ("\nCombo gợi ý: " + "; ".join(" + ".join(c["items"]) + f" (lift {c['lift']})" for c in cb[:3]) if cb else "")
        return dict(answer=text, intent="menu", data=dict(menu=mm, combos=cb), sources=["orders"])
    if any(k in t for k in ("gio", "mo cua", "dong cua", "ca lam")):
        h = hours.analyze(rid)
        text = (f"Khung đóng cửa có nhu cầu bỏ lỡ nhất: {DOW[h['missed'][0]['dow']]}, {h['missed'][0]['hour']}h (~{h['missed'][0]['est_orders_per_week']} đơn/tuần)." if h["missed"] else "Chưa thấy khung giờ bỏ lỡ đáng kể.")
        return dict(answer=text, intent="hours", data=h, sources=["browse_hourly"])
    if any(k in t for k in ("doanh thu", "bao nhieu don", "so don", "ban duoc")):
        lab, row, rng = metric("revenue", rid, days)
        lab2, row2, _ = metric("orders", rid, days)
        text = f"{rng}: doanh thu {_n(row['v'])}đ từ {_n(row['n'])} đơn đã giao; tổng {_n(row2['v'])} đơn, {_n(row2['rejected'] or 0)} bị từ chối/hủy."
        return dict(answer=text, intent="metrics", data=dict(revenue=row, orders=row2, period=rng.split(" đến ")), sources=["orders"])
    b = briefing.build(rid, name)
    text = "\n".join([b["headline"] + "."] + [f"- {a['title']}: {a['detail']}" for a in b["actions"][:3]])
    return dict(answer=text, intent="briefing", data=dict(actions=b["actions"][:5]), sources=["briefing"])
