"""Phân tích dữ liệu trước khi dựng mô hình: số phần mỗi món mỗi ngày (đã bù phần bị che) liên quan đến yếu tố nào.
Mỗi quan sát được chia cho mức trung bình của chính món đó, để món bán chạy và món bán chậm so được với nhau.
Chỉ đọc dữ liệu hệ thống, không đọc đáp án ẩn. Chạy: python -m eval.run_correlation -> eval/correlation.json
"""
import json
from datetime import timedelta
from pathlib import Path

import pandas as pd

from advisor import data, db, forecast

COLS = ["promo", "roll_dow", "roll7", "price_ratio", "tmax", "rain_mm", "is_exam", "match_imp"]

if __name__ == "__main__":
    names = db.q("select id, name from eatzy_restaurant_db.restaurants").set_index("id")["name"].to_dict()
    frames = []
    for rid in db.q("select distinct restaurant_id from eatzy_order_db.orders order by 1")["restaurant_id"]:
        f, _ = forecast._frame(int(rid), data.today() - timedelta(days=1))
        if f is not None:
            frames.append(f.assign(rid=int(rid)))
    a = pd.concat(frames, ignore_index=True)
    mean = a.groupby(["rid", "dish_id"])["demand"].transform("mean")
    a["idx"] = a["demand"] / mean
    a["roll7"], a["roll_dow"] = a["roll7"] / mean, a["roll_dow"] / mean
    a["idx_dow"] = a["idx"] / a.groupby("dow")["idx"].transform("mean")  # đã bỏ ảnh hưởng của thứ
    wet, dry = a["rain_mm"] >= 5, a["rain_mm"] < 1
    rain = {names[r]: round((g.loc[wet[g.index], "idx_dow"].mean() / g.loc[dry[g.index], "idx_dow"].mean() - 1) * 100, 1) for r, g in a.groupby("rid")}
    pr = a.groupby("promo")["idx_dow"].mean()
    out = dict(rows=len(a), dishes=int(a["dish_id"].nunique()), demand_per_dish_day=dict(median=round(a["demand"].median(), 1), p10=float(a["demand"].quantile(.1)), p90=float(a["demand"].quantile(.9))),
               by_weekday_pct={int(k): round((v - 1) * 100, 1) for k, v in a.groupby("dow")["idx"].mean().items()},
               promo_day_vs_normal_pct=round((pr[1] / pr[0] - 1) * 100, 1),
               rain_vs_dry_pct=dict(all=round((a.loc[wet, "idx_dow"].mean() / a.loc[dry, "idx_dow"].mean() - 1) * 100, 1), by_restaurant=dict(sorted(rain.items(), key=lambda x: -x[1]))),
               spearman={c: round(float(a[[c, "idx"]].corr(method="spearman").iloc[0, 1]), 2) for c in COLS})
    Path(__file__).with_name("correlation.json").write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(out, ensure_ascii=False, indent=1))
