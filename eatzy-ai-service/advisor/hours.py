"""Giờ mở cửa và ca nhân viên (docs/ai-advisor/16): nhu cầu bỏ lỡ khi đóng cửa, giờ mở nhưng lỗ."""
from datetime import timedelta

import numpy as np
import pandas as pd

from . import data, db


def _minutes(start: str, end: str) -> dict:
    """Số phút của từng giờ trong ngày nằm trong khoảng [start, end); end ≤ start nghĩa là qua đêm."""
    a, b = (int(x[:2]) * 60 + int(x[3:5]) for x in (start, end))
    out: dict = {}
    for m in (range(a, b) if b > a else list(range(a, 1440)) + list(range(0, b))):
        out[m // 60] = out.get(m // 60, 0) + 1
    return out


def shift_cost_by_hour(shifts: pd.DataFrame) -> dict:
    """Lương trung bình phải trả trong từng giờ của một ngày: chỉ cộng ca nào đang trực giờ đó, ca trực nửa giờ thì tính nửa."""
    cost: dict = {}
    for s, e, n, w in zip(shifts["start_time"], shifts["end_time"], shifts["headcount"], shifts["hourly_wage"]):
        for h, m in _minutes(s, e).items():
            cost[h] = cost.get(h, 0.0) + float(n) * float(w) * m / 60 / 7
    return cost


def analyze(rid: int, days: int = 56) -> dict:
    b = data.browse(rid)
    asof = data.today()
    b = b[b["day"] >= asof - timedelta(days=days)]
    if b.empty:
        return dict(missed=[], low_hours=[])
    b["dow"] = [d.weekday() for d in b["day"]]
    openb = b[b["is_open"] == 1]
    conv = (openb.groupby("hour")["orders"].sum() / openb.groupby("hour")["views"].sum().replace(0, np.nan)).fillna(openb["orders"].sum() / max(openb["views"].sum(), 1))
    closed = b[b["is_open"] == 0].groupby(["dow", "hour"])["views"].agg(["sum", "count"]).reset_index()
    closed = closed[closed["sum"] > 0]
    weeks = max(1, days // 7)
    hdr = data.order_headers(rid, asof - timedelta(days=days))
    delivered = hdr[hdr["order_status"] == "DELIVERED"]
    avg_order = float(delivered["subtotal"].mean()) if len(delivered) else 0.0
    ci = db.q("select avg(cost_price/price) as r from eatzy_restaurant_db.dishes where restaurant_id=:r and price>0", r=rid)["r"].iloc[0]
    margin = 1 - float(ci or .35)
    missed = []
    for _, r in closed.iterrows():
        views_per_week = r["sum"] / weeks
        est_orders = views_per_week * float(conv.get(int(r["hour"]), conv.mean()))
        if est_orders >= 1.0:
            missed.append(dict(dow=int(r["dow"]), hour=int(r["hour"]), views_per_week=round(float(views_per_week), 1), est_orders_per_week=round(float(est_orders), 1),
                               est_profit_per_week=round(float(est_orders * avg_order * margin))))
    missed.sort(key=lambda x: -x["est_profit_per_week"])
    # giờ mở nhưng lãi gộp không bù được chi phí ca
    shifts = db.q("select day_of_week, role, headcount, hourly_wage, start_time, end_time from eatzy_restaurant_db.staff_shifts where restaurant_id=:r", r=rid)
    staff_cost = shift_cost_by_hour(shifts)
    # xét mọi giờ trong khung mở cửa, kể cả giờ hầu như không có đơn (trước đây bị loại vì "ít đơn", nên bỏ sót đúng những giờ lỗ nhất)
    oh = db.q("select open_time, close_time from eatzy_restaurant_db.opening_hours where restaurant_id=:r", r=rid)
    open_hours = set()
    for o, c in zip(oh["open_time"], oh["close_time"]):
        open_hours |= set(_minutes(o, c))
    n_days = max(delivered["day"].nunique(), 1)
    rev_h = delivered.groupby("hour")["subtotal"].sum()
    cnt_h = delivered.groupby("hour").size()
    low = []
    for h in sorted(open_hours):
        gross = float(rev_h.get(h, 0.0)) * margin / n_days
        wage = staff_cost.get(h, 0.0)
        if gross < wage * 0.9:
            low.append(dict(hour=int(h), avg_gross_profit=round(gross), staff_cost_per_hour=round(wage), orders_per_hour=round(float(cnt_h.get(h, 0)) / n_days, 2)))
    low.sort(key=lambda x: x["avg_gross_profit"])
    return dict(missed=missed[:6], low_hours=low[:6], assumptions="Ước lượng nhu cầu bỏ lỡ = lượt xem lúc đóng cửa × tỉ lệ chuyển đổi cùng giờ lúc mở; chưa tính huỷ/nhập thêm hàng.")
