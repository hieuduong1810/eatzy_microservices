"""Câu hỏi nghiên cứu 1: thời tiết giúp dự báo tốt hơn bao nhiêu?

So hai mô hình giống hệt nhau, chỉ khác tập đặc trưng: có / không có 4 cột thời tiết
(rain_mm, rain_hours, tmax, app_max). Đánh giá theo thời gian trên 3 khoảng 14 ngày liên tiếp
(huấn luyện bằng dữ liệu trước mỗi khoảng), cộng dồn mọi quán.
Chạy: docker exec eatzy-ai-service python -m eval.run_weather_ablation
"""
import json
import sys
from datetime import date, timedelta

import numpy as np

sys.path.insert(0, ".")
from advisor import data, db, forecast  # noqa: E402

WX = ["rain_mm", "rain_hours", "tmax", "app_max"]
FULL = list(forecast.FEATS)
NOWX = [c for c in FULL if c not in WX]
NOEV = [c for c in FULL if c != "match_imp"]
def restaurant_ids():
    df = db.q("select restaurant_id from eatzy_sim_db.sim_restaurant order by restaurant_id")
    return [int(x) for x in df["restaurant_id"]]


def run():
    acc = {k: dict(abs_full=0.0, abs_no=0.0, y=0.0, n=0) for k in ("all", "rain", "dry", "hot")}
    ev = dict(abs_full=0.0, abs_no=0.0, y=0.0)
    per_rest = []
    for rid in restaurant_ids():
        f, _ = forecast._frame(rid, data.today() - timedelta(days=1))
        if f is None:
            continue
        r_full = r_no = r_y = 0.0
        last = f["day"].max()
        for k in (0, 1, 2):
            hi = last - timedelta(days=14 * k)
            lo = hi - timedelta(days=14)
            tr, te = f[f["day"] <= lo], f[(f["day"] > lo) & (f["day"] <= hi)]
            if len(tr) < 200 or te.empty:
                continue
            y = te["demand"].values
            forecast.FEATS = FULL
            e_full = np.abs(y - forecast._pred(forecast._fit(tr), te)[1])
            forecast.FEATS = NOWX
            e_no = np.abs(y - forecast._pred(forecast._fit(tr), te)[1])
            forecast.FEATS = NOEV
            e_noev = np.abs(y - forecast._pred(forecast._fit(tr), te)[1])
            forecast.FEATS = FULL
            ev["abs_full"] += float(e_full.sum()); ev["abs_no"] += float(e_noev.sum()); ev["y"] += float(y.sum())
            masks = dict(all=np.ones(len(te), bool), rain=(te["rain_mm"].values >= 5), dry=(te["rain_mm"].values < 1), hot=(te["tmax"].values >= 34))
            for name, m in masks.items():
                acc[name]["abs_full"] += float(e_full[m].sum())
                acc[name]["abs_no"] += float(e_no[m].sum())
                acc[name]["y"] += float(y[m].sum())
                acc[name]["n"] += int(m.sum())
            r_full += float(e_full.sum()); r_no += float(e_no.sum()); r_y += float(y.sum())
        if r_y > 0:
            per_rest.append(dict(restaurant_id=rid, wape_with_weather=round(r_full / r_y, 4), wape_without_weather=round(r_no / r_y, 4)))
    out = {}
    for name, a in acc.items():
        if a["y"] > 0:
            out[name] = dict(rows=a["n"], wape_with_weather=round(a["abs_full"] / a["y"], 4), wape_without_weather=round(a["abs_no"] / a["y"], 4),
                             relative_gain_pct=round(100 * (a["abs_no"] - a["abs_full"]) / a["abs_no"], 2))
    better = sum(1 for r in per_rest if r["wape_with_weather"] < r["wape_without_weather"])
    out["restaurants_better_with_weather"] = f"{better}/{len(per_rest)}"
    out["match_imp_feature"] = dict(wape_with=round(ev["abs_full"] / ev["y"], 4), wape_without=round(ev["abs_no"] / ev["y"], 4),
                                    relative_gain_pct=round(100 * (ev["abs_no"] - ev["abs_full"]) / ev["abs_no"], 2), rows_note="cùng 3 khoảng 14 ngày, 15 quán")
    out["per_restaurant"] = per_rest
    out["features_removed"] = WX
    return out


if __name__ == "__main__":
    res = run()
    print(json.dumps(res, ensure_ascii=False, indent=1))
    with open("eval/weather_ablation.json", "w", encoding="utf-8") as fh:
        json.dump(res, fh, ensure_ascii=False, indent=1)
