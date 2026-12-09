"""Giờ mở cửa và ca nhân viên (docs/ai-advisor/16): nhu cầu bỏ lỡ khi đóng cửa, giờ mở nhưng lỗ."""
from datetime import timedelta

import numpy as np
import pandas as pd

from . import data, db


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
    shifts = db.q("select day_of_week, role, headcount, hourly_wage from eatzy_restaurant_db.staff_shifts where restaurant_id=:r", r=rid)
    staff_cost = float((shifts["headcount"] * shifts["hourly_wage"]).sum() / 7) if len(shifts) else 0.0  # chi phí giờ trung bình mỗi ngày
    per = delivered.groupby(["day", "hour"]).agg(rev=("subtotal", "sum")).reset_index()
    by_hour = per.groupby("hour")["rev"].mean() / 1.0
    low = []
    n_days = max(delivered["day"].nunique(), 1)
    for h, rev in by_hour.items():
        gross = rev * margin * len(per[per["hour"] == h]) / n_days
        if gross < staff_cost * 0.9 and len(per[per["hour"] == h]) / n_days > 0.2:
            low.append(dict(hour=int(h), avg_gross_profit=round(float(gross)), staff_cost_per_hour=round(staff_cost), orders_per_hour=round(float(len(delivered[delivered["hour"] == h]) / n_days), 2)))
    low.sort(key=lambda x: x["avg_gross_profit"])
    return dict(missed=missed[:6], low_hours=low[:6], assumptions="Ước lượng nhu cầu bỏ lỡ = lượt xem lúc đóng cửa × tỉ lệ chuyển đổi cùng giờ lúc mở; chưa tính huỷ/nhập thêm hàng.")
