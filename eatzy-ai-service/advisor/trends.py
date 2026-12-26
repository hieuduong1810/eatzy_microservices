"""Xu hướng loại món toàn khu (docs/ai-advisor/16, mục 1): tỷ trọng theo tuần của từng loại món (`dish_type`) trong các quán có bán loại đó.
Nhãn RISING / DECLINING khi đường hồi quy trọng số của tỷ trọng theo tuần có độ dốc khác 0 rõ (|z| >= 3) và thay đổi tương đối >= 15% trên cửa sổ."""
from datetime import date, timedelta

import numpy as np
import pandas as pd

from . import data, db

MIN_WEEKLY_QTY = 30     # dưới mức này (cộng mọi quán bán loại đó) thì chưa đủ dữ liệu để kết luận
WINDOW_WEEKS = 6
Z_MIN = 3.0
MIN_REL_CHANGE = 0.15


def weekly_shares(asof: date | None = None) -> pd.DataFrame:
    """Hàng: (tuần bắt đầu thứ Hai, loại món); cột: qty, total (tổng số phần của các quán có bán loại đó trong tuần), share, n_restaurants. Chỉ lấy tuần đã đủ 7 ngày tới asof."""
    asof = asof or data.today() - timedelta(days=1)
    df = db.q(f"""select {data.LOCAL} as day, o.restaurant_id, d.dish_type, sum(oi.quantity) as qty
                  from eatzy_order_db.orders o join eatzy_order_db.order_items oi on oi.order_id=o.id
                  join eatzy_restaurant_db.dishes d on d.id=oi.dish_id
                  where o.order_status='DELIVERED' group by 1, 2, 3""")
    df["day"] = pd.to_datetime(df["day"])
    df = df[df["day"].dt.date <= asof]
    df["week"] = (df["day"] - pd.to_timedelta(df["day"].dt.weekday, unit="D")).dt.date
    last_full = asof - timedelta(days=asof.weekday() + 1) if asof.weekday() != 6 else asof  # Chủ nhật gần nhất đã kết thúc
    df = df[df["week"] + timedelta(days=6) <= last_full]
    tot = df.groupby(["week", "restaurant_id"])["qty"].sum().rename("rest_total").reset_index()
    g = df.groupby(["week", "dish_type", "restaurant_id"])["qty"].sum().reset_index().merge(tot, on=["week", "restaurant_id"])
    # chỉ tính các quán có bán loại này (đã có đơn loại này ít nhất 1 lần trong dữ liệu)
    sellers = df.groupby("dish_type")["restaurant_id"].unique().to_dict()
    rows = []
    for (wk, ty), x in g.groupby(["week", "dish_type"]):
        sel = tot[(tot["week"] == wk) & (tot["restaurant_id"].isin(sellers[ty]))]
        rows.append(dict(week=wk, dish_type=ty, qty=float(x["qty"].sum()), total=float(sel["rest_total"].sum()), n_restaurants=int(x["restaurant_id"].nunique())))
    out = pd.DataFrame(rows)
    out["share"] = out["qty"] / out["total"]
    return out


def classify(sh: pd.DataFrame, weeks: int = WINDOW_WEEKS) -> list[dict]:
    out = []
    for ty, g in sh.groupby("dish_type"):
        g = g.sort_values("week").tail(weeks)
        label, z, rel = "STABLE", 0.0, 0.0
        if len(g) >= weeks - 1 and g["qty"].sum() >= MIN_WEEKLY_QTY * len(g):
            x = np.arange(len(g), dtype=float)
            p, n = g["share"].values, g["total"].values
            var = np.maximum(p * (1 - p), 1e-4) / n          # phương sai nhị thức của tỷ trọng từng tuần
            w = 1.0 / var
            xm = np.sum(w * x) / w.sum()
            sxx = np.sum(w * (x - xm) ** 2)
            slope = np.sum(w * (x - xm) * (p - np.sum(w * p) / w.sum())) / sxx
            z = float(slope / np.sqrt(1.0 / sxx))
            fit0 = np.sum(w * p) / w.sum() + slope * (0 - xm)
            fit1 = np.sum(w * p) / w.sum() + slope * (len(g) - 1 - xm)
            rel = float((fit1 - fit0) / max(fit0, 1e-6))
            if abs(z) >= Z_MIN and abs(rel) >= MIN_REL_CHANGE:
                label = "RISING" if z > 0 else "DECLINING"
        else:
            label = "NO_DATA"
        out.append(dict(dish_type=ty, label=label, z=round(z, 2), rel_change=round(rel, 3), share_now=round(float(g["share"].iloc[-1]), 4),
                        restaurants=int(g["n_restaurants"].max()), weeks=len(g)))
    return sorted(out, key=lambda r: -abs(r["z"]))


def area_trends(asof: date | None = None, weeks: int = WINDOW_WEEKS) -> list[dict]:
    return classify(weekly_shares(asof), weeks)
