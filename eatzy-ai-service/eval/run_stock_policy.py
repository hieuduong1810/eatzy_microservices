"""CH2: số phần chuẩn bị theo newsvendor so với cách hiện tại (trung bình 7 ngày × 1,1), chấm bằng nhu cầu thật (bán + bị mất).

Đo trên ba khoảng 14 ngày không chồng nhau; mỗi khoảng chỉ huấn luyện bằng dữ liệu trước đó. Khoảng tin cậy: bootstrap theo quán.
"interpolated" là bản đầu của hệ thống (nội suy thẳng giữa P10, P50, P90), giữ lại để thấy vì sao phải sửa.
Chạy riêng: python -m eval.run_stock_policy  (cập nhật mục stock_policy trong eval/results.json)
"""
import json
from datetime import date, timedelta
from pathlib import Path

import numpy as np
import pandas as pd

from advisor import db, forecast

FOLDS, DAYS = 3, 14


def _interpolated(q10, q50, q90, cr):
    lo, hi = (q50 - q10) / 0.4, (q90 - q50) / 0.4
    return np.ceil(np.interp(cr, [0.02, 0.1, 0.5, 0.9, 0.98], [max(q10 - lo * 0.08, 0), q10, q50, q90, q90 + hi * 0.08]))


def _rows() -> pd.DataFrame:
    lost = db.q("select day, dish_id, sum(lost_qty) as lost from eatzy_sim_db.sim_lost_demand group by 1, 2")
    lost["day"] = pd.to_datetime(lost["day"]).dt.date
    lmap = {(d, i): float(q) for d, i, q in zip(lost["day"], lost["dish_id"], lost["lost"])}
    out = []
    for rid in db.q("select distinct restaurant_id from eatzy_order_db.orders order by 1")["restaurant_id"]:
        f, aux = forecast._frame(int(rid), date(2026, 12, 8))
        if f is None:
            continue
        t = aux[0]
        info = t.drop_duplicates("dish_id").set_index("dish_id")
        qty = t.set_index(["day", "dish_id"])["qty"].to_dict()
        for fold in range(FOLDS):
            hi = f["day"].max() - timedelta(days=DAYS * fold)
            lo = hi - timedelta(days=DAYS)
            tr, te = f[f["day"] <= lo], f[(f["day"] > lo) & (f["day"] <= hi)]
            mdl = forecast._fit(tr)
            mu, p = forecast._mean(mdl, te), forecast._pred(mdl, te)
            for i, (_, r) in enumerate(te.iterrows()):
                inf = info.loc[r["dish_id"]]
                if inf["perishability"] == "LOW":
                    continue
                price, cost = float(inf["price_now"]), float(inf["cost_price"] or inf["price_now"] * .35)
                rec, cu, co, cr = forecast.newsvendor(mu[i], mdl[1], price, cost, float(inf["salvage_rate"] or 0))
                demand = qty[(r["day"], r["dish_id"])] + lmap.get((r["day"], r["dish_id"]), 0)
                for name, q in (("newsvendor", rec), ("interpolated", _interpolated(*p[:, i], cr)), ("baseline", np.ceil(r["roll7"] * 1.1))):
                    over = max(q - demand, 0)
                    out.append((int(rid), fold, name, cu * min(demand, q) - co * over, min(demand, q), over, co * over))
    return pd.DataFrame(out, columns=["rid", "fold", "policy", "profit", "served", "wasted", "waste_cost"])


def _gain(g: pd.DataFrame, name: str, col: str = "profit") -> float:
    s = g.groupby("policy")[col].sum()
    return float((s[name] / s["baseline"] - 1) * 100)


def measure() -> dict:
    d = _rows()
    last = d[d["fold"] == 0].groupby("policy")[["profit", "served", "wasted", "waste_cost"]].sum()
    piv = d.groupby(["rid", "policy"])["profit"].sum().unstack()
    rng = np.random.default_rng(20261224)
    boot = []
    for _ in range(2000):
        s = piv.iloc[rng.integers(0, len(piv), len(piv))].sum()
        boot.append((s["newsvendor"] / s["baseline"] - 1) * 100)
    tot = d.groupby("policy")[["profit", "served", "wasted", "waste_cost"]].sum()
    return dict(
        profit_newsvendor=round(last.loc["newsvendor", "profit"]), profit_baseline=round(last.loc["baseline", "profit"]),
        gain_pct=round(_gain(d[d["fold"] == 0], "newsvendor"), 2),
        units_served_newsvendor=round(last.loc["newsvendor", "served"]), units_served_baseline=round(last.loc["baseline", "served"]),
        all_folds=dict(
            days=FOLDS * DAYS, gain_pct_by_fold=[round(_gain(d[d["fold"] == k], "newsvendor"), 2) for k in range(FOLDS)],
            gain_pct=round(_gain(d, "newsvendor"), 2), gain_ci95_pct=[round(float(x), 2) for x in np.percentile(boot, [2.5, 97.5])],
            restaurants_better=f"{int((piv['newsvendor'] > piv['baseline']).sum())}/{len(piv)}",
            totals={k: {c: round(float(v)) for c, v in r.items()} for k, r in tot.to_dict("index").items()},
            wasted_units_change_pct=round(_gain(d, "newsvendor", "wasted"), 1), waste_cost_change_pct=round(_gain(d, "newsvendor", "waste_cost"), 1)),
        interpolated=dict(gain_pct_by_fold=[round(_gain(d[d["fold"] == k], "interpolated"), 2) for k in range(FOLDS)], gain_pct=round(_gain(d, "interpolated"), 2),
                          waste_cost_change_pct=round(_gain(d, "interpolated", "waste_cost"), 1)),
        caveat="Nhu cầu thật xấp xỉ bằng bán + nhu cầu bị mất; baseline = trung bình 7 ngày × 1,1 (xấp xỉ chính sách chủ quán).")


if __name__ == "__main__":
    f = Path(__file__).with_name("results.json")
    res = json.loads(f.read_text(encoding="utf-8"))
    res["stock_policy"] = measure()
    f.write_text(json.dumps(res, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(res["stock_policy"], ensure_ascii=False, indent=1))
