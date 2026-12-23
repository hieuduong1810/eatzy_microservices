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


# Tham số kiểm định CUSUM trên tỷ lệ hao hụt từng kỳ kiểm kê (docs/ai-advisor/15, 19)
CUSUM_WARMUP = 6       # số kỳ tối thiểu làm mức nền trước khi bắt đầu kiểm định
CUSUM_K = 0.5          # độ lệch cho phép (đơn vị độ lệch chuẩn) trước khi cộng dồn
CUSUM_H = 5.0          # ngưỡng báo động (đơn vị độ lệch chuẩn); chọn trên lưới 4–6 để bắt S9 mà gần như không báo nhầm (xem docs 19)
SD_FLOOR = 0.01        # sàn độ lệch chuẩn: tránh chia cho số quá nhỏ ở nguyên liệu rất ổn định
MIN_EXCESS = 0.03      # chênh tối thiểu so với mức nền (3 điểm phần trăm tiêu hao) để coi là có ý nghĩa thực tế


def cusum(rates: list[float], warmup: int = CUSUM_WARMUP, k: float = CUSUM_K, h: float = CUSUM_H, floor: float = SD_FLOOR, min_excess: float = MIN_EXCESS) -> dict:
    """CUSUM một phía (chỉ bắt hao hụt tăng) trên chuỗi tỷ lệ hao hụt theo kỳ.
    Mức nền và độ lệch chuẩn của kỳ i lấy từ trung vị và MAD của các kỳ trước nó (bền với vài kỳ đã bị nhiễm).
    Trả về chỉ số kỳ báo động đầu tiên (hoặc None), trạng thái CUSUM ở kỳ cuối và chênh so với mức nền ở kỳ cuối."""
    c, first, z_last, base_last = 0.0, None, 0.0, 0.0
    for i in range(len(rates)):
        if i < warmup:
            continue
        prev = np.asarray(rates[:i], float)
        med = float(np.median(prev))
        sd = max(1.4826 * float(np.median(np.abs(prev - med))), floor)
        z = (rates[i] - med) / sd
        c = max(0.0, c + z - k)
        base_last, z_last = med, z
        if first is None and c > h and rates[i] - med >= min_excess:
            first = i
    return dict(first_alarm=first, stat=round(c, 2), baseline=base_last, z_last=round(z_last, 2),
                active=bool(len(rates) > warmup and c > h and rates[-1] - base_last >= min_excess))


def periods(tx: pd.DataFrame) -> dict:
    """Từ lịch sử giao dịch kho của một quán, tách thành các kỳ giữa hai lần kiểm kê cho từng nguyên liệu: {(id, tên): [kỳ...]}."""
    out = {}
    for (iid, name), g in tx.groupby(["ingredient_id", "name"]):
        bal, cons, last_count, per = None, 0.0, None, []
        for ty, q, ts in zip(g["type"], g["qty"].astype(float), g["ts"]):
            if ty == "STOCKTAKE":
                if last_count is not None and bal is not None:
                    diff = q - bal
                    per.append(dict(ts=ts, theoretical=bal, counted=q, diff=diff, consumed=cons, rate=(-diff / cons) if cons > 0 else 0.0))
                bal, cons, last_count = q, 0.0, q
            elif ty in ("RECEIPT", "ADJUST"):
                bal = (bal or 0) + q
            elif ty in ("CONSUMPTION", "WASTE"):
                bal = (bal or 0) - q
                cons += q
        out[(int(iid), name)] = per
    return out


def variance(rid: int, weeks: int = 8, upto=None, method: str = "cusum", tx: pd.DataFrame | None = None) -> list[dict]:
    """Chênh lệch kiểm kê: tồn đếm được − tồn lý thuyết (đầu kỳ + nhập − tiêu hao theo định mức − hủy), tính theo từng kỳ giữa hai lần kiểm kê.
    method='cusum' (mặc định): kiểm định CUSUM trên tỷ lệ hao hụt, bắt được ngay từ kỳ kiểm kê đầu tiên sau khi hao hụt tăng.
    method='two_period': luật cũ (hai kỳ gần nhất cùng cao hơn mức nền), giữ lại để so sánh trong đánh giá."""
    if tx is None:
        tx = db.q("""select t.ingredient_id, i.name, t.type, t.qty, t.ts from eatzy_restaurant_db.stock_transactions t
                     join eatzy_restaurant_db.ingredients i on i.id=t.ingredient_id where t.restaurant_id=:r order by t.ts""", r=rid)
    if upto is not None:
        tx = tx[tx["ts"] <= pd.Timestamp(upto)]
    rows = []
    for (iid, name), per in periods(tx).items():
        recent = per[-weeks:]
        if not recent:
            continue
        last2 = float(np.mean([p["rate"] for p in recent[-2:]]))
        earlier = [p["rate"] for p in recent[:-2]]
        base = float(np.mean(earlier)) if len(earlier) >= 3 else 0.0
        if method == "two_period":
            # cảnh báo khi 2 kỳ gần nhất cao hơn hẳn mức nền của chính nguyên liệu này
            flag = len(recent) >= 5 and last2 - base >= 0.04 and all(p["rate"] > base + 0.02 for p in recent[-2:])
            stat = None
        else:
            cs = cusum([p["rate"] for p in per])
            flag, stat, base = cs["active"], cs["stat"], cs["baseline"]
        rows.append(dict(ingredient_id=iid, name=name, flagged=bool(flag), avg_rate_last2=round(last2, 4), baseline_rate=round(base, 4), cusum=stat,
                         series=[dict(week_end=str(p["ts"].date()), rate=round(p["rate"], 4), diff=round(p["diff"], 1)) for p in recent]))
    return sorted(rows, key=lambda r: -r["avg_rate_last2"])
