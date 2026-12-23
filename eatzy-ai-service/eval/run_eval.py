"""Đánh giá Eatzy Advisor với đáp án ẩn của bộ mô phỏng (docs/ai-advisor/11). Chạy trong container ai-service:
    docker exec eatzy-ai-service python -m eval.run_eval
Chỉ script này đọc eatzy_sim_db. Kết quả ghi ra eval/results.json và in dạng bảng."""
import json
import sys
from collections import defaultdict
from datetime import date, timedelta

import numpy as np
import pandas as pd

from advisor import data, db, forecast, inventory, pricing, reviews

out = {}
rests = db.q("select restaurant_id, restaurant_key from eatzy_sim_db.sim_restaurant order by restaurant_id")


def prf(tp, fp, fn):
    p = tp / (tp + fp) if tp + fp else 0.0
    r = tp / (tp + fn) if tp + fn else 0.0
    return dict(precision=round(p, 3), recall=round(r, 3), f1=round(2 * p * r / (p + r), 3) if p + r else 0.0)


# 1. Trích xuất vấn đề từ văn bản đánh giá (so với mã vấn đề đáp án)
truth = db.q("select review_id, issue_code from eatzy_sim_db.sim_review_truth where polarity='negative'")
tmap = truth.groupby("review_id")["issue_code"].apply(set).to_dict()
cnt = defaultdict(lambda: [0, 0, 0])
n_rev = 0
rv_all = {}
for rid in rests["restaurant_id"]:
    df = reviews.load(int(rid))
    rv_all[int(rid)] = df
    df = df[df["comment"].notna() & (df["comment"].str.len() > 0)]
    for _, r in df.iterrows():
        n_rev += 1
        pred, gold = set(r["issues"]), tmap.get(int(r["id"]), set())
        for c in pred | gold:
            cnt[c][0 if (c in pred and c in gold) else (1 if c in pred else 2)] += 1
tp, fp, fn = (sum(v[i] for v in cnt.values()) for i in range(3))
out["extraction"] = dict(n_reviews_with_text=n_rev, micro=prf(tp, fp, fn), per_code={k: prf(*v) | dict(support=v[0] + v[2]) for k, v in sorted(cnt.items())},
                         caveat="Văn bản do mẫu sinh ra: kết quả này là cận trên, chưa phải độ chính xác trên văn bản người thật.")

# 2. Phát hiện sự cố: độ trễ so với ngày bắt đầu, và báo động giả
SCEN = [("S1", "ga_a", "SAUCE_SPILL", date(2026, 10, 5)), ("S3", "bun_c", "BLAND", date(2026, 11, 2)), ("S14", "com_b", "TOO_SALTY", date(2026, 11, 9))]
det = {}
key2id = dict(zip(rests["restaurant_key"], rests["restaurant_id"]))
for code, rkey, issue, start in SCEN:
    rid = int(key2id[rkey])
    first = None
    for k in range(-7, 40):
        d = start + timedelta(days=k)
        if any(a["code"] == issue for a in reviews.alerts(rid, d, df=rv_all[rid])):
            first = d
            break
    det[code] = dict(restaurant=rkey, issue=issue, start=str(start), first_alert=str(first) if first else None,
                     delay_days=(first - start).days if first else None)
# báo động giả: quét mỗi tuần, mọi quán, đếm cảnh báo không thuộc cửa sổ sự cố (±14 ngày sau khi sự cố kết thúc)
windows = {("ga_a", "SAUCE_SPILL"): (date(2026, 10, 5), date(2026, 11, 8)), ("bun_c", "BLAND"): (date(2026, 11, 2), date(2026, 12, 8)),
           ("com_b", "TOO_SALTY"): (date(2026, 11, 9), date(2026, 12, 8))}
false_alarms, scans = 0, 0
rid2key = {int(v): k for k, v in key2id.items()}
d = date(2026, 10, 1)
while d <= date(2026, 12, 8):
    for rid in rests["restaurant_id"]:
        rid = int(rid)
        scans += 1
        for a in reviews.alerts(rid, d, df=rv_all[rid]):
            w = windows.get((rid2key[rid], a["code"]))
            if not (w and w[0] <= d <= w[1]):
                false_alarms += 1
    d += timedelta(days=7)
out["incident_detection"] = dict(scenarios=det, restaurant_week_scans=scans, false_alarms=false_alarms, false_alarm_rate=round(false_alarms / scans, 3))

# 3. Thất thoát nguyên liệu (S9: ga_a từ 23/11): kiểm định CUSUM so với luật hai kỳ cũ (chi tiết ở eval/scenarios_eval.py)
from eval import scenarios_eval  # noqa: E402

ids_ = scenarios_eval._rests()
v9 = {}
# nhãn = ngày Chủ nhật kiểm kê; upto = hết ngày hôm sau (giờ kiểm kê 23:00 địa phương = 16:00 UTC nằm trong ngày đó)
for label, upto in (("2026-11-22", "2026-11-23"), ("2026-11-29", "2026-11-30"), ("2026-12-06", "2026-12-07"), ("2026-12-08", "2026-12-09")):
    v9[label] = {m: [x["name"] for x in inventory.variance(int(key2id["ga_a"]), upto=upto, method=m) if x["flagged"]] for m in ("two_period", "cusum")}
out["shrinkage"] = dict(ga_a_flagged_by_cutoff=v9, **scenarios_eval.shrinkage(ids_))

# 4. Dự báo nhu cầu và chính sách số lượng chuẩn bị
rows, pol = [], []
for rid in rests["restaurant_id"]:
    rid = int(rid)
    m = forecast.evaluate(rid)
    if m:
        rows.append(m)
if rows:
    w = np.array([r["n"] for r in rows], float)
    out["forecast"] = {k: round(float(np.average([r[k] for r in rows], weights=w)), 4) for k in rows[0] if k != "n"} | dict(restaurants=len(rows))
# chính sách newsvendor so với baseline của chủ quán trên 14 ngày cuối, đo bằng nhu cầu thật (bán + bị mất)
gain = []
lost = db.q("select day, dish_id, lost_qty from eatzy_sim_db.sim_lost_demand")
lost["day"] = pd.to_datetime(lost["day"]).dt.date
lmap = lost.groupby(["day", "dish_id"])["lost_qty"].sum().to_dict()
tot_new = tot_base = 0.0
sold_new = sold_base = 0.0
for rid in rests["restaurant_id"]:
    rid = int(rid)
    f, aux = forecast._frame(rid, date(2026, 12, 8))
    if f is None:
        continue
    cut = f["day"].max() - timedelta(days=14)
    tr, te = f[f["day"] <= cut], f[f["day"] > cut]
    mdl = forecast._fit(tr)
    p = forecast._pred(mdl, te)
    t, _ = aux
    info = t.drop_duplicates("dish_id").set_index("dish_id")
    for i, (_, r) in enumerate(te.iterrows()):
        inf = info.loc[r["dish_id"]]
        if inf["perishability"] == "LOW":
            continue
        price, cost, salv = float(inf["price_now"]), float(inf["cost_price"] or inf["price_now"] * .35), float(inf["salvage_rate"] or 0)
        rec, cu, co, _ = forecast.newsvendor(p[0][i], p[1][i], p[2][i], price, cost, salv)
        base = r["roll7"] * 1.1
        sold = t[(t["day"] == r["day"]) & (t["dish_id"] == r["dish_id"])]["qty"].iloc[0]
        D = sold + lmap.get((r["day"], r["dish_id"]), 0)
        for q, acc in ((np.ceil(rec), "new"), (np.ceil(base), "base")):
            pr = cu * min(D, q) - co * max(q - D, 0)
            if acc == "new":
                tot_new += pr
                sold_new += min(D, q)
            else:
                tot_base += pr
                sold_base += min(D, q)
out["stock_policy"] = dict(profit_newsvendor=round(tot_new), profit_baseline=round(tot_base), gain_pct=round((tot_new - tot_base) / abs(tot_base) * 100, 2) if tot_base else None,
                           units_served_newsvendor=round(sold_new), units_served_baseline=round(sold_base),
                           caveat="Nhu cầu thật xấp xỉ bằng bán + nhu cầu bị mất; baseline = trung bình 7 ngày × 1,1 (xấp xỉ chính sách chủ quán).")

# 5. Độ co giãn giá so với đáp án
truth_e = db.q("select dish_id, epsilon from eatzy_sim_db.sim_elasticity").set_index("dish_id")["epsilon"].astype(float)
errs, cover, reliable, total = [], [], 0, 0
all_err = []
for rid in rests["restaurant_id"]:
    el = pricing.elasticities(int(rid))
    if el.empty:
        continue
    for _, r in el.iterrows():
        total += 1
        if r["epsilon"] is None or pd.isna(r["epsilon"]):
            continue
        e = float(truth_e[r["dish_id"]])
        all_err.append(abs(r["epsilon"] - e))
        if r["reliable"]:
            reliable += 1
            errs.append(abs(r["epsilon"] - e))
            cover.append(r["ci_low"] <= e <= r["ci_high"])
out["elasticity"] = dict(dishes=total, with_estimate=len(all_err), reliable=reliable, mae_all=round(float(np.mean(all_err)), 3) if all_err else None,
                         mae_reliable=round(float(np.mean(errs)), 3) if errs else None, ci90_coverage_reliable=round(float(np.mean(cover)), 3) if cover else None)

# 6. Kịch bản S4 (nhu cầu bị che), S10 (bóng đá), S11 (xu hướng loại món), S12 và S13 (giờ mở cửa)
out["football_s10"] = scenarios_eval.football(ids_)
out["masked_demand_s4"] = scenarios_eval.masked_demand(ids_)
out["trend_s11"] = scenarios_eval.trend_s11(ids_)
out["hours_s12_s13"] = scenarios_eval.hours_s12_s13(ids_)

json.dump(out, open("eval/results.json", "w"), ensure_ascii=False, indent=2, default=str)
print(json.dumps(out, ensure_ascii=False, indent=2, default=str))
