"""Công cụ chỉ đọc cho tác tử: bọc đúng các bộ phân tích có sẵn (forecast/inventory/reviews/pricing/menu/hours/chat.metric).
`restaurant_id` do server gán, KHÔNG phải tham số LLM điền. Không có text-to-SQL. Kết quả cắt gọn để tiết kiệm token."""
from __future__ import annotations

import json
from dataclasses import dataclass
from typing import Callable

import numpy as np
import pandas as pd

AGENTS = {
    "review": "Chuyên gia đánh giá của khách: vấn đề đang tăng, điểm sao, tỉ lệ trả lời",
    "demand_ops": "Chuyên gia dự báo nhu cầu, tồn kho nguyên liệu, giờ mở cửa, doanh thu và số đơn",
    "pricing_menu": "Chuyên gia giá, khuyến mãi, ma trận thực đơn và combo",
}


def clean(o):
    """Chuyển DataFrame/numpy/ngày về JSON thuần (NaN -> null)."""
    if isinstance(o, pd.DataFrame):
        o = o.to_dict("records")
    return json.loads(json.dumps(o, default=lambda x: None if (isinstance(x, float) and np.isnan(x)) else (x.isoformat() if hasattr(x, "isoformat") else (float(x) if isinstance(x, np.floating) else (int(x) if isinstance(x, np.integer) else str(x)))), ensure_ascii=False).replace("NaN", "null"))


@dataclass
class Tool:
    name: str
    agent: str
    doc: str
    fn: Callable  # (rid, **args) -> JSON-able
    args: dict  # tên -> (min, max, mặc định) cho tham số số nguyên

    def run(self, rid: int, args: dict | None = None) -> dict:
        clean_args = {}
        for k, (lo, hi, dflt) in self.args.items():
            v = (args or {}).get(k, dflt)
            try:
                v = int(v)
            except (TypeError, ValueError):
                v = dflt
            clean_args[k] = min(max(v, lo), hi)
        return clean(self.fn(rid, **clean_args))


def _revenue(rid, days):
    from .. import chat
    lab, row, rng = chat.metric("revenue", rid, days)
    lab2, row2, _ = chat.metric("orders", rid, days)
    return dict(period=rng, revenue_vnd=row["v"], delivered_orders=row["n"], total_orders=row2["v"], rejected_orders=row2["rejected"] or 0)


def _forecast(rid, horizon):
    from .. import forecast
    fc = forecast.predict(rid, horizon=horizon).sort_values("q50", ascending=False).head(8)
    cols = [c for c in ("date", "name", "q10", "q50", "q90", "recommended_qty") if c in fc.columns]
    return [{k: (round(v, 1) if isinstance(v, float) else v) for k, v in r.items()} for r in fc[cols].to_dict("records")]


def _inventory(rid):
    from .. import inventory
    items = inventory.purchasing(rid)["items"]
    keep = ("name", "unit", "on_hand", "days_left", "suggest_order_qty", "supplier")
    return [{k: i.get(k) for k in keep} for i in sorted(items, key=lambda i: i.get("days_left", 99))[:8]]


def _review_summary(rid):
    from .. import reviews
    return reviews.summary(rid)


def _review_alerts(rid):
    from .. import reviews
    return [dict(code=a["code"], label=a["label"], recent_rate=round(a["recent_rate"], 3), baseline_rate=round(a["baseline_rate"], 3), n_mentions=a["n_mentions"],
                 first_seen=a["first_seen"], action=a["actions"][0]) for a in reviews.alerts(rid)]


def _pricing(rid):
    from .. import pricing
    return [dict(name=i["name"], discount_pct=i["discount_pct"], delta_profit_per_day=i["delta_profit"], epsilon=i["epsilon"]) for i in pricing.promo_ideas(rid)]


def _menu(rid):
    from .. import menu
    return [dict(name=i["name"], cls=i["cls"], qty=i["qty"]) for i in menu.matrix(rid)["items"][:8]]


def _combos(rid):
    from .. import menu
    return [dict(items=c["items"], lift=c["lift"]) for c in menu.combos(rid)[:5]]


def _hours(rid):
    from .. import hours
    h = hours.analyze(rid)
    return dict(missed=h.get("missed", [])[:3])


TOOLS: dict[str, Tool] = {t.name: t for t in [
    Tool("review_summary", "review", "Tổng quan 28 ngày: số đánh giá n, điểm sao trung bình avg_rating, tỉ lệ trả lời reply_rate, top_issues (mã vấn đề, số lượt)", _review_summary, {}),
    Tool("review_alerts", "review", "Các vấn đề đánh giá đang tăng bất thường (recent_rate so với baseline_rate, first_seen) kèm hành động gợi ý", _review_alerts, {}),
    Tool("demand_forecast", "demand_ops", "Dự báo số phần bán theo món (q10/q50/q90, số phần nên chuẩn bị) cho 1-7 ngày tới; tham số horizon", _forecast, {"horizon": (1, 7, 1)}),
    Tool("inventory_plan", "demand_ops", "Tồn nguyên liệu (on_hand), số ngày còn đủ (days_left), số lượng nên đặt (suggest_order_qty)", _inventory, {}),
    Tool("opening_hours", "demand_ops", "Khung giờ đóng cửa nhưng có nhu cầu bị bỏ lỡ (dow 0=Thứ Hai, hour, est_orders_per_week)", _hours, {}),
    Tool("revenue_orders", "demand_ops", "Doanh thu (VND), số đơn đã giao, tổng đơn, đơn bị từ chối trong N ngày gần nhất; tham số days", _revenue, {"days": (1, 90, 7)}),
    Tool("promo_ideas", "pricing_menu", "Đề xuất khuyến mãi có lợi nhuận kỳ vọng dương: discount_pct, delta_profit_per_day, epsilon", _pricing, {}),
    Tool("menu_matrix", "pricing_menu", "Phân loại món theo ma trận Kasavana-Smith (cls) và số phần bán qty trong 28 ngày", _menu, {}),
    Tool("combo_rules", "pricing_menu", "Combo gợi ý theo luật kết hợp (items, lift)", _combos, {}),
]}


def tools_for(agent: str | None) -> list[Tool]:
    return [t for t in TOOLS.values() if agent is None or t.agent == agent]


def catalog(agent: str | None) -> str:
    out = []
    for t in tools_for(agent):
        a = ", ".join(f"{k} ({lo}-{hi}, mặc định {d})" for k, (lo, hi, d) in t.args.items()) or "không có tham số"
        out.append(f"- {t.name}: {t.doc}. Tham số: {a}")
    return "\n".join(out)
