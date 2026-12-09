"""Nguyên liệu và nhập hàng (docs/ai-advisor/15): nhu cầu nguyên liệu từ dự báo món × định mức, gợi ý nhập theo (R,S), đối chiếu kiểm kê."""
import math
from datetime import date, timedelta

import numpy as np
import pandas as pd

from . import data, db, forecast


def ingredients(rid: int) -> pd.DataFrame:
    return db.q("""select i.id as ingredient_id, i.name, i.unit, i.unit_cost, i.shelf_life_days, i.pack_size, i.min_order_qty, i.safety_days,
                          s.name as supplier, s.lead_time_days, s.order_cutoff_time, coalesce(st.on_hand_qty,0) as on_hand
                   from eatzy_restaurant_db.ingredients i left join eatzy_restaurant_db.suppliers s on s.id=i.supplier_id
                   left join eatzy_restaurant_db.ingredient_stock st on st.ingredient_id=i.id where i.restaurant_id=:r""", r=rid)


def bom(rid: int) -> pd.DataFrame:
    return db.q("""select di.dish_id, di.ingredient_id, di.qty_per_portion, coalesce(di.waste_pct,0) as waste_pct
                   from eatzy_restaurant_db.dish_ingredients di join eatzy_restaurant_db.dishes d on d.id=di.dish_id where d.restaurant_id=:r""", r=rid)


def purchasing(rid: int, fc: pd.DataFrame | None = None, horizon: int = 3) -> dict:
    fc = forecast.predict(rid, horizon=horizon) if fc is None else fc
    ing, b = ingredients(rid), bom(rid)
    if fc.empty or ing.empty:
        return dict(items=[])
    fc = fc.copy()
    fc["use_qty"] = fc["recommended_qty"].fillna(fc["q50"]).astype(float)
    fc.loc[fc["recommended_qty"].isna(), "use_qty"] = fc["q50"]
    j = fc.merge(b, on="dish_id")
    j["need"] = j["use_qty"] * j["qty_per_portion"] * (1 + j["waste_pct"])
    need = j.groupby(["date", "ingredient_id"])["need"].sum().reset_index()
    out = []
    for _, r in ing.iterrows():
        n = need[need["ingredient_id"] == r["ingredient_id"]].sort_values("date")["need"].values
        if len(n) == 0:
            continue
        daily = float(n.mean())
        lead = int(r["lead_time_days"] or 1)
        cover = int(lead + (r["safety_days"] or 2))
        target = daily * (cover + 1)
        short = max(0.0, target - float(r["on_hand"]))
        pack = max(float(r["pack_size"] or 1), 1.0)
        qty = max(float(r["min_order_qty"] or 0), math.ceil(short / pack) * pack) if short > 0 else 0.0
        days_left = float(r["on_hand"]) / daily if daily > 0 else None
        over = bool(r["shelf_life_days"] and r["shelf_life_days"] <= 5 and daily > 0 and float(r["on_hand"]) > daily * r["shelf_life_days"] * 1.2)
        out.append(dict(ingredient_id=int(r["ingredient_id"]), name=r["name"], unit=r["unit"], on_hand=round(float(r["on_hand"]), 1), daily_need=round(daily, 1),
                        days_left=round(days_left, 1) if days_left is not None else None, supplier=r["supplier"], lead_time_days=lead, order_cutoff=r["order_cutoff_time"],
                        suggest_order_qty=round(qty, 1), est_cost=round(qty * float(r["unit_cost"] or 0)), overstock_risk=over,
                        urgent=bool(days_left is not None and days_left < lead + 0.5)))
    out.sort(key=lambda x: (not x["urgent"], -(x["suggest_order_qty"] > 0), x["days_left"] if x["days_left"] is not None else 99))
    return dict(items=out)


def variance(rid: int, weeks: int = 8, upto=None) -> list[dict]:
    """Chênh lệch kiểm kê: tồn đếm được − tồn lý thuyết (đầu kỳ + nhập − tiêu hao theo định mức − hủy), tính theo từng kỳ giữa hai lần kiểm kê."""
    tx = db.q("""select t.ingredient_id, i.name, t.type, t.qty, t.ts from eatzy_restaurant_db.stock_transactions t
                 join eatzy_restaurant_db.ingredients i on i.id=t.ingredient_id where t.restaurant_id=:r order by t.ts""", r=rid)
    if upto is not None:
        tx = tx[tx["ts"] <= pd.Timestamp(upto)]
    rows = []
    for (iid, name), g in tx.groupby(["ingredient_id", "name"]):
        bal, cons, last_count, per = None, 0.0, None, []
        for _, t in g.iterrows():
            ty, q = t["type"], float(t["qty"])
            if ty == "STOCKTAKE":
                if last_count is not None and bal is not None:
                    diff = q - bal
                    per.append(dict(ts=t["ts"], theoretical=bal, counted=q, diff=diff, consumed=cons, rate=(-diff / cons) if cons > 0 else 0.0))
                bal, cons, last_count = q, 0.0, q
            elif ty == "RECEIPT" or ty == "ADJUST":
                bal = (bal or 0) + q
            elif ty in ("CONSUMPTION", "WASTE"):
                bal = (bal or 0) - q
                cons += q
        recent = per[-weeks:]
        if recent:
            last2 = float(np.mean([p["rate"] for p in recent[-2:]]))
            earlier = [p["rate"] for p in recent[:-2]]
            base = float(np.mean(earlier)) if len(earlier) >= 3 else 0.0
            # cảnh báo khi 2 kỳ gần nhất cao hơn hẳn mức nền của chính nguyên liệu này (mức nền ổn định = định mức khai báo lệch, xử lý bằng hiệu chỉnh định mức)
            flag = len(recent) >= 5 and last2 - base >= 0.04 and all(p["rate"] > base + 0.02 for p in recent[-2:])
            rows.append(dict(ingredient_id=int(iid), name=name, flagged=bool(flag), avg_rate_last2=round(last2, 4), baseline_rate=round(base, 4),
                             series=[dict(week_end=str(p["ts"].date()), rate=round(p["rate"], 4), diff=round(p["diff"], 1)) for p in recent]))
    return sorted(rows, key=lambda r: -r["avg_rate_last2"])
