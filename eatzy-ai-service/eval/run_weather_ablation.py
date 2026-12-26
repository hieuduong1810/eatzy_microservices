"""Câu hỏi nghiên cứu 1: thời tiết giúp dự báo tốt hơn bao nhiêu?

So hai mô hình giống hệt nhau, chỉ khác tập đặc trưng: có / không có 4 cột thời tiết
(rain_mm, rain_hours, tmax, app_max). Đánh giá theo thời gian trên 3 khoảng 14 ngày liên tiếp
(huấn luyện bằng dữ liệu trước mỗi khoảng), cộng dồn mọi quán. Mỗi quán là một bài toán độc lập nên chạy song song theo quán.
Chạy: docker exec eatzy-ai-service python -m eval.run_weather_ablation [--workers N]
"""
import argparse
import json
import multiprocessing
import os
import sys
from concurrent.futures import ProcessPoolExecutor
from datetime import timedelta

import numpy as np

sys.path.insert(0, ".")
from advisor import data, db, forecast  # noqa: E402

WX = ["rain_mm", "rain_hours", "tmax", "app_max"]
FULL = list(forecast.FEATS)
NOWX = [c for c in FULL if c not in WX]
NOEV = [c for c in FULL if c != "match_imp"]
FOLDS = 3
GROUPS = ("all", "rain", "dry", "hot")


def restaurant_ids():
    df = db.q("select restaurant_id from eatzy_sim_db.sim_restaurant order by restaurant_id")
    return [int(x) for x in df["restaurant_id"]]


def one(rid: int) -> dict | None:
    """Tổng sai số tuyệt đối của ba bộ đặc trưng cho một quán, theo nhóm ngày."""
    f, _ = forecast._frame(rid, data.today() - timedelta(days=1))
    if f is None:
        return None
    acc = {k: dict(full=0.0, no=0.0, noev=0.0, y=0.0, n=0) for k in GROUPS}
    folds, last = [], f["day"].max()
    for k in range(FOLDS):
        hi = last - timedelta(days=14 * k)
        lo = hi - timedelta(days=14)
        tr, te = f[f["day"] <= lo], f[(f["day"] > lo) & (f["day"] <= hi)]
        if len(tr) < 200 or te.empty:
            continue
        y, err = te["demand"].values, {}
        for name, feats in (("full", FULL), ("no", NOWX), ("noev", NOEV)):
            forecast.FEATS = feats
            err[name] = np.abs(y - forecast._pred(forecast._fit(tr), te)[1])
        forecast.FEATS = FULL
        rain, tmax = te["rain_mm"].values, te["tmax"].values
        masks = dict(all=np.ones(len(te), bool), rain=rain >= 5, dry=rain < 1, hot=tmax >= 34)
        for g, m in masks.items():
            for name in err:
                acc[g][name] += float(err[name][m].sum())
            acc[g]["y"] += float(y[m].sum())
            acc[g]["n"] += int(m.sum())
        folds.append(dict(from_day=str(lo), to_day=str(hi), y=float(y.sum()), full=float(err["full"].sum()), no=float(err["no"].sum())))
    return dict(restaurant_id=rid, acc=acc, folds=folds)


def run(workers: int = 1) -> dict:
    ids = restaurant_ids()
    if workers > 1:
        with ProcessPoolExecutor(workers, mp_context=multiprocessing.get_context("spawn")) as ex:  # không chia sẻ kết nối CSDL như fork
            parts = [p for p in ex.map(one, ids) if p]
    else:
        parts = [p for p in map(one, ids) if p]
    tot = {g: {k: sum(p["acc"][g][k] for p in parts) for k in ("full", "no", "noev", "y", "n")} for g in GROUPS}
    out = {}
    for g, a in tot.items():
        if a["y"] > 0:
            out[g] = dict(rows=int(a["n"]), wape_with_weather=round(a["full"] / a["y"], 4), wape_without_weather=round(a["no"] / a["y"], 4),
                          relative_gain_pct=round(100 * (a["no"] - a["full"]) / a["no"], 2))
    per = [dict(restaurant_id=p["restaurant_id"], wape_with_weather=round(p["acc"]["all"]["full"] / p["acc"]["all"]["y"], 4),
                wape_without_weather=round(p["acc"]["all"]["no"] / p["acc"]["all"]["y"], 4)) for p in parts if p["acc"]["all"]["y"] > 0]
    out["restaurants_better_with_weather"] = f"{sum(r['wape_with_weather'] < r['wape_without_weather'] for r in per)}/{len(per)}"
    # khoảng tin cậy bootstrap 95% của mức cải thiện tương đối, lấy mẫu lại theo quán
    rng = np.random.default_rng(2026)
    fu = np.array([p["acc"]["all"]["full"] for p in parts]); no = np.array([p["acc"]["all"]["no"] for p in parts])
    idx = rng.integers(0, len(parts), (5000, len(parts)))
    gains = 100 * (no[idx].sum(1) - fu[idx].sum(1)) / no[idx].sum(1)
    out["gain_ci95_pct"] = [round(float(np.percentile(gains, 2.5)), 2), round(float(np.percentile(gains, 97.5)), 2)]
    out["by_fold"] = []
    for i in range(FOLDS):
        fs = [p["folds"][i] for p in parts if len(p["folds"]) > i]
        y, a, b = (sum(x[k] for x in fs) for k in ("y", "full", "no"))
        out["by_fold"].append(dict(from_day=fs[0]["from_day"], to_day=fs[0]["to_day"], wape_with_weather=round(a / y, 4), wape_without_weather=round(b / y, 4),
                                   relative_gain_pct=round(100 * (b - a) / b, 2)))
    a = tot["all"]
    out["match_imp_feature"] = dict(wape_with=round(a["full"] / a["y"], 4), wape_without=round(a["noev"] / a["y"], 4),
                                    relative_gain_pct=round(100 * (a["noev"] - a["full"]) / a["noev"], 2), rows_note="cùng 3 khoảng 14 ngày, 15 quán")
    out["per_restaurant"] = per
    out["features_removed"] = WX
    out["folds"] = FOLDS
    return out


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--workers", type=int, default=int(os.getenv("EVAL_WORKERS", "1")))
    res = run(ap.parse_args().workers)
    print(json.dumps(res, ensure_ascii=False, indent=1))
    with open("eval/weather_ablation.json", "w", encoding="utf-8") as fh:
        json.dump(res, fh, ensure_ascii=False, indent=1)
