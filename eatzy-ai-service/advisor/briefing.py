"""Ghép các bộ phân tích thành bản tin sáng cho một quán, kèm danh sách hành động có bằng chứng (docs/ai-advisor/09, 10)."""
import json
import logging
from datetime import datetime

import numpy as np

from . import config, data, db, english, forecast, hours, inventory, menu, pricing, reviews
from .llm import Budget, GeminiClient, LLMError, critic

log = logging.getLogger("advisor.briefing")


def _n(v):
    return f"{v:,.0f}".replace(",", ".")


def _fmt_money(v):
    return f"{int(round(v)):,}".replace(",", ".") + "đ"


def build(rid: int, name: str, narrated: bool = True) -> dict:
    """`narrated=False`: chưa viết lời mở đầu, để nơi gọi viết theo ngôn ngữ của người đọc."""
    asof = data.today()
    fc = forecast.predict(rid, horizon=3)
    today_fc = fc[fc["date"] == asof] if not fc.empty else fc
    plan = inventory.purchasing(rid, fc)
    var = inventory.variance(rid)
    al = reviews.alerts(rid)
    rsum = reviews.summary(rid)
    ideas = pricing.promo_ideas(rid, fc)
    mm = menu.matrix(rid)
    cb = menu.combos(rid)
    hr = hours.analyze(rid)
    drafts = reviews.draft_replies(rid, 5)
    actions = []

    for a in al:
        actions.append(dict(key=f"review:{a['code']}", category="REVIEW", priority=100 + a["z"], title=f"{a['label']} đang tăng trong đánh giá",
                            detail=f"{a['n_mentions']}/{a['n_recent']} đánh giá 14 ngày gần nhất nhắc vấn đề này ({a['recent_rate']:.0%}, trước đó {a['baseline_rate']:.0%}), bắt đầu từ {a['first_seen']}.",
                            suggestions=a["actions"], checks=a["check"], evidence=dict(z=a["z"], first_seen=a["first_seen"]),
                            facts={k: a[k] for k in ("n_mentions", "n_recent", "recent_rate", "baseline_rate", "first_seen")}))
    for v in var:
        if v["flagged"]:
            actions.append(dict(key=f"variance:{v['ingredient_id']}", category="INVENTORY", priority=95, title=f"Hao hụt bất thường: {v['name']}",
                                detail=f"Kiểm kê 2 tuần gần nhất thấp hơn tồn lý thuyết khoảng {v['avg_rate_last2']:.0%} lượng tiêu hao (trước đó thường chỉ {v['baseline_rate']:.0%}). Kiểm tra định mức, hao hụt chế biến, nhập kho.",
                                suggestions=["Cân lại định lượng một mẻ", "Đối chiếu phiếu nhập và hóa đơn", "Kiểm kê đột xuất cuối ca"], evidence=v["series"][-3:],
                                facts={k: v[k] for k in ("name", "avg_rate_last2", "baseline_rate")}))
    for it in plan["items"]:
        if it["urgent"] and it["suggest_order_qty"] > 0:
            actions.append(dict(key=f"order:{it['ingredient_id']}", category="PURCHASING", priority=90, title=f"Đặt thêm {it['name']}",
                                detail=f"Tồn {_n(it["on_hand"])} {it['unit']} đủ khoảng {it['days_left']} ngày, giao mất {it['lead_time_days']} ngày"
                                       + (f", chốt đơn trước {it['order_cutoff']}" if it["order_cutoff"] else "") + f". Gợi ý đặt {_n(it["suggest_order_qty"])} {it['unit']} (~{_fmt_money(it['est_cost'])}).",
                                suggestions=[f"Đặt {_n(it["suggest_order_qty"])} {it['unit']} từ {it['supplier']}"], evidence=it))
    for i in ideas[:2]:
        actions.append(dict(key=f"promo:{i['dish_id']}", category="PRICING", priority=60 + i["delta_profit"] / 1000, title=f"Giảm {i['discount_pct']}% {i['name']}",
                            detail=f"Độ co giãn ước lượng {i['epsilon']} (khoảng tin cậy 90%: {i['ci'][0]} đến {i['ci'][1]}). Lợi nhuận kỳ vọng +{_fmt_money(i['delta_profit'])}/ngày, trường hợp xấu nhất vẫn +{_fmt_money(i['delta_profit_worst'])}.",
                            suggestions=[f"Chạy khuyến mãi {i['discount_pct']}% cho {i['name']} ngày {i['date']}"], evidence=i))
    for m in hr["missed"][:1]:
        days = ["Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ nhật"]
        actions.append(dict(key=f"hours:{m['dow']}:{m['hour']}", category="HOURS", priority=55, title=f"Cân nhắc mở thêm khung {m['hour']}h {days[m['dow']]}",
                            detail=f"Có khoảng {m['views_per_week']} lượt xem mỗi tuần lúc đóng cửa, ước tính ~{m['est_orders_per_week']} đơn bỏ lỡ (~{_fmt_money(m['est_profit_per_week'])} lãi gộp/tuần). Đây là ước lượng, nên thử 2 tuần.",
                            suggestions=["Mở thêm khung này 2 tuần rồi đo lại"], evidence=m))
    for s in mm["items"]:
        if s["cls"] == "Plowhorse" and s["mix"] > 0.1:
            actions.append(dict(key=f"menu:{s['dish_id']}", category="MENU", priority=40, title=f"{s['name']}: bán chạy nhưng lãi mỏng",
                                detail=f"Bán {_n(s['qty'])} phần trong 28 ngày, lãi gộp {_fmt_money(s['contribution_margin'])}/phần (trung bình thực đơn {_fmt_money(mm['thresholds']['avg_cm'])}).",
                                suggestions=["Giảm giá vốn, hoặc tăng giá nhẹ nếu khách không nhạy với giá"], evidence=s, facts=dict(s, avg_cm=mm["thresholds"]["avg_cm"])))
            break
    actions.sort(key=lambda a: -a["priority"])

    prep = []
    for _, r in today_fc.iterrows():
        prep.append(dict(dish_id=int(r["dish_id"]), name=r["name"], q10=round(r["q10"], 1), q50=round(r["q50"], 1), q90=round(r["q90"], 1),
                         recommended_qty=None if r["recommended_qty"] is None or (isinstance(r["recommended_qty"], float) and np.isnan(r["recommended_qty"])) else int(r["recommended_qty"]),
                         baseline_qty=None if r["baseline_qty"] is None or (isinstance(r["baseline_qty"], float) and np.isnan(r["baseline_qty"])) else float(r["baseline_qty"]),
                         exp_profit_gain=None if r["exp_profit_gain"] is None or (isinstance(r["exp_profit_gain"], float) and np.isnan(r["exp_profit_gain"])) else round(float(r["exp_profit_gain"]))))
    weather_note, weather_facts = None, None
    if not today_fc.empty:
        w = today_fc.iloc[0]
        weather_facts = dict(tmax=float(w["tmax"]), rain_mm=float(w["rain_mm"]))
        weather_note = f"Dự báo hôm nay: tối đa {w['tmax']:.0f}°C, mưa {w['rain_mm']:.1f} mm."
    headline = f"{len(actions)} việc cần xem" + (f", ưu tiên: {actions[0]['title']}" if actions else "")
    out = dict(restaurant_id=rid, restaurant_name=name, as_of=str(asof), generated_at=datetime.utcnow().isoformat() + "Z", headline=headline, weather=weather_note, weather_facts=weather_facts,
               prep=sorted(prep, key=lambda p: -p["q50"]), actions=actions, purchasing=plan["items"][:12], reviews=dict(summary=rsum, alerts=al, drafts=drafts),
               pricing=ideas, menu=mm, combos=cb, hours=hr, variance=[v for v in var if v["flagged"]], data_notes=[
                   "Dữ liệu là mô phỏng có thời tiết thật (Open-Meteo); văn bản đánh giá sinh bằng mẫu.",
                   "Bộ trích xuất đánh giá là từ điển, chưa đo trên văn bản người thật.",
                   "Dự báo nhiều ngày dùng đặc trưng trượt tại thời điểm hiện tại, không đệ quy."])
    out["narration"] = narrate(out) if narrated else ""
    return out


def narrate(b: dict, client=None, lang: str = "vi") -> str:
    """Lời mở đầu bản tin. Có khóa LLM thì nhờ LLM diễn đạt, nhưng mọi con số phải khớp dữ kiện đưa vào (cùng bộ phản biện với hỏi đáp);
    thiếu khóa, lỗi nhà cung cấp hoặc có số không căn cứ thì dùng câu tóm tắt dựng sẵn."""
    template = f"{b['headline']}."
    if client is None and not config.GEMINI_KEY:
        return template
    facts = dict(headline=b["headline"], weather=b["weather"], actions=[dict(title=a["title"], detail=a["detail"]) for a in b["actions"][:3]])
    try:
        client = client or GeminiClient(budget=Budget(max_calls=1, max_total_tokens=8_000), timeout=20, max_retries=1)  # không để bản tin chờ lâu
        text = client.generate(english.NARRATOR if lang == "en" else "Bạn là cố vấn vận hành quán ăn. Viết 3-5 câu tiếng Việt, giọng thân thiện, xưng 'mình', gọi chủ quán là 'bạn'. Chỉ dùng số liệu trong JSON, không bịa, không tự tính thêm. "
                               "Nêu các việc đầu tiên nên làm. Viết văn xuôi, không gạch đầu dòng, không ký hiệu markdown.", json.dumps(facts, ensure_ascii=False), temperature=0.3, max_tokens=500, tag="briefing").text.strip()
    except LLMError as e:
        log.warning("Bản tin dùng câu dựng sẵn vì LLM lỗi: %s", type(e).__name__)
        return template
    v = critic.verify(text, {"briefing": facts})
    if not text or not v["ok"]:
        log.warning("Bản tin dùng câu dựng sẵn vì lời LLM có số không căn cứ: %s", v["unsupported"])
        return template
    return text


def persist(b: dict):
    db.ensure_ai_schema()
    db.run(f"insert into {config.AI_SCHEMA}.advisor_report(restaurant_id,kind,as_of,created_at,payload) values(:r,'briefing',:d,now(),:p)", r=b["restaurant_id"], d=b["as_of"],
           p=json.dumps(b, ensure_ascii=False, default=str))
    for a in b["actions"]:
        key = f"{b['as_of']}:{a['key']}"
        exists = db.q(f"select id from {config.AI_SCHEMA}.action_audit where restaurant_id=:r and action_key=:k", r=b["restaurant_id"], k=key)
        if exists.empty:
            db.run(f"insert into {config.AI_SCHEMA}.action_audit(restaurant_id,action_key,category,title,payload,status,created_at) values(:r,:k,:c,:t,:p,'PROPOSED',now())",
                   r=b["restaurant_id"], k=key, c=a["category"], t=a["title"], p=json.dumps(a, ensure_ascii=False, default=str))
        else:  # chưa quyết định thì cập nhật theo số liệu mới; đã quyết định thì giữ nguyên làm bằng chứng
            db.run(f"update {config.AI_SCHEMA}.action_audit set title=:t, payload=:p where id=:i and status='PROPOSED'",
                   i=int(exists.iloc[0]["id"]), t=a["title"], p=json.dumps(a, ensure_ascii=False, default=str))
