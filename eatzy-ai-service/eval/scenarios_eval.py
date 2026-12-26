"""Đo các kịch bản S4, S9, S10, S11, S12, S13 với đáp án ẩn (docs/ai-advisor/11 và 19). Được gọi từ eval/run_eval.py.
Chỉ module này (cùng run_eval.py) đọc eatzy_sim_db và các hằng số đáp án ẩn bên dưới."""
from collections import defaultdict
from datetime import date, timedelta

import numpy as np
import pandas as pd

from advisor import data, db, forecast, hours, inventory, menu, trends

S9_START = date(2026, 11, 23)
S9_ING = ("Đùi gà", "Ức gà")
FOOTBALL_UPLIFT = {1: 0.20, 2: 0.27, 3: 0.35}          # đáp án ẩn S10
FOOTBALL_KEYS = ("ga_a", "pizza_e", "an_e", "an_h")


def _rests():
    r = db.q("select restaurant_id, restaurant_key from eatzy_sim_db.sim_restaurant order by restaurant_id")
    return {int(i): k for i, k in zip(r["restaurant_id"], r["restaurant_key"])}


def _sundays(a: date, b: date):
    d = a + timedelta(days=(6 - a.weekday()) % 7)
    while d <= b:
        yield d
        d += timedelta(days=7)


def _tx(rid: int):
    return db.q("""select t.ingredient_id, i.name, t.type, t.qty, t.ts from eatzy_restaurant_db.stock_transactions t
                   join eatzy_restaurant_db.ingredients i on i.id=t.ingredient_id where t.restaurant_id=:r order by t.ts""", r=rid)


def two_period(rates: list[float], weeks: int = 8) -> bool:
    """Luật cũ: hai kỳ gần nhất cùng cao hơn mức nền (trung bình các kỳ trước đó trong 8 kỳ gần nhất)."""
    recent = rates[-weeks:]
    if len(recent) < 5:
        return False
    last2 = float(np.mean(recent[-2:]))
    earlier = recent[:-2]
    base = float(np.mean(earlier)) if len(earlier) >= 3 else 0.0
    return last2 - base >= 0.04 and all(r > base + 0.02 for r in recent[-2:])


def cusum_flag(rates: list[float]) -> bool:
    return bool(inventory.cusum(rates)["active"])


METHODS = {"two_period": two_period, "cusum": cusum_flag}


def shrinkage(ids: dict) -> dict:
    key2id = {v: k for k, v in ids.items()}
    series, dates = {}, {}
    for rid, key in ids.items():
        for (iid, name), per in inventory.periods(_tx(rid)).items():
            series[(key, name)] = [p["rate"] for p in per]
            dates[(key, name)] = [p["ts"].date() for p in per]
    # (a) S9: thời điểm báo đầu tiên của từng nguyên liệu bị thất thoát, theo từng luật
    s9 = {}
    for m, fn in METHODS.items():
        res = {}
        for name in S9_ING:
            rates, ds = series.get(("ga_a", name), []), dates.get(("ga_a", name), [])
            first = next((ds[i] for i in range(len(rates)) if ds[i] >= S9_START and fn(rates[:i + 1])), None)
            res[name] = dict(first_alert=str(first) if first else None, delay_days=(first - S9_START).days if first else None)
        s9[m] = res
    # (b) báo nhầm: quét mọi Chủ nhật 18/10–06/12, mọi (quán, nguyên liệu) trừ hai nguyên liệu S9 của Gà rán A sau 23/11
    cut = list(_sundays(date(2026, 10, 18), date(2026, 12, 6)))
    fp = {m: dict(trials=0, flags=0, series=set()) for m in METHODS}
    for (key, name), rates in series.items():
        ds = dates[(key, name)]
        for c in cut:
            n = sum(1 for d in ds if d <= c)
            if n < 6:
                continue
            if key == "ga_a" and name in S9_ING and c >= S9_START:
                continue
            for m, fn in METHODS.items():
                fp[m]["trials"] += 1
                if fn(rates[:n]):
                    fp[m]["flags"] += 1
                    fp[m]["series"].add(f"{key}/{name}")
    fp_out = {m: dict(series_weeks=v["trials"], false_flags=v["flags"], distinct_series=sorted(v["series"])) for m, v in fp.items()}
    # (c) trạng thái cuối kỳ (như lần đo đầu): số cờ ở mọi quán khác Gà rán A tại 08/12
    final = {m: sum(len([x for x in inventory.variance(rid, upto="2026-12-08", method=m) if x["flagged"]]) for rid in ids if rid != key2id["ga_a"]) for m in METHODS}
    # (d) độ nhạy: cộng thêm tỷ lệ hao hụt delta vào mọi chuỗi (trừ Gà rán A) từ kỳ thứ 9, đo tỷ lệ bắt được và độ trễ (số kỳ kiểm kê)
    power = {}
    for delta in (0.04, 0.06, 0.08, 0.12):
        row = {m: dict(detected=0, total=0, delays=[]) for m in METHODS}
        for (key, name), rates in series.items():
            if key == "ga_a" or len(rates) < 12:
                continue
            for m, fn in METHODS.items():
                if fn(rates[:8]):
                    continue  # đã báo trước khi cộng hao hụt: bỏ khỏi mẫu
                row[m]["total"] += 1
                inj = rates[:8] + [r + delta for r in rates[8:]]
                hit = next((i - 8 for i in range(8, len(inj)) if fn(inj[:i + 1])), None)
                if hit is not None:
                    row[m]["detected"] += 1
                    row[m]["delays"].append(hit)
        power[str(delta)] = {m: dict(detected=v["detected"], total=v["total"], rate=round(v["detected"] / max(v["total"], 1), 3),
                                     mean_delay_periods=round(float(np.mean(v["delays"])), 2) if v["delays"] else None) for m, v in row.items()}
    return dict(s9=s9, false_alarms_weekly_scan=fp_out, flags_final_state_other_restaurants=final, injection_power=power,
                config=dict(cusum=dict(warmup=inventory.CUSUM_WARMUP, k=inventory.CUSUM_K, h=inventory.CUSUM_H, sd_floor=inventory.SD_FLOOR, min_excess=inventory.MIN_EXCESS),
                            note="Chu kỳ kiểm kê là mỗi Chủ nhật nên độ trễ tối thiểu của S9 (bắt đầu thứ Hai 23/11) là 6 ngày. Tham số CUSUM chọn trên dữ liệu lần sinh trước (seed 2026, chưa có S10), đo lại trên dữ liệu sinh lại."))


# --------------------------------------------------------------------------------------------- S10, S4: dự báo
def _folds(f, k=3, days=14):
    last = f["day"].max()
    for i in range(k):
        hi = last - timedelta(days=days * i)
        lo = hi - timedelta(days=days)
        yield f[f["day"] <= lo], f[(f["day"] > lo) & (f["day"] <= hi)]


def football(ids: dict) -> dict:
    full = list(forecast.FEATS)
    nomatch = [c for c in full if c != "match_imp"]
    acc = {g: {s: dict(full=0.0, no=0.0, y=0.0, n=0) for s in ("all", "match", "nomatch")} for g in ("football_restaurants", "other_restaurants")}
    for rid, key in ids.items():
        f, _ = forecast._frame(rid, data.today() - timedelta(days=1))
        if f is None:
            continue
        g = "football_restaurants" if key in FOOTBALL_KEYS else "other_restaurants"
        for tr, te in _folds(f):
            if len(tr) < 200 or te.empty:
                continue
            y = te["demand"].values
            forecast.FEATS = full
            e_full = np.abs(y - forecast._pred(forecast._fit(tr), te)[1])
            forecast.FEATS = nomatch
            e_no = np.abs(y - forecast._pred(forecast._fit(tr), te)[1])
            forecast.FEATS = full
            m = te["match_imp"].values > 0
            for s, mask in (("all", np.ones(len(te), bool)), ("match", m), ("nomatch", ~m)):
                a = acc[g][s]
                a["full"] += float(e_full[mask].sum()); a["no"] += float(e_no[mask].sum()); a["y"] += float(y[mask].sum()); a["n"] += int(mask.sum())
    ablation = {g: {s: dict(rows=a["n"], wape_with_event=round(a["full"] / a["y"], 4) if a["y"] else None, wape_without_event=round(a["no"] / a["y"], 4) if a["y"] else None,
                            relative_gain_pct=round(100 * (a["no"] - a["full"]) / a["no"], 2) if a["no"] else None) for s, a in d.items()} for g, d in acc.items()}
    # hiệu ứng thực nhận được trong đơn hàng: số đơn trong khung giờ [-1h, +2h] quanh giờ đá, so với cùng khung giờ và cùng thứ ở các tối không có trận
    ev = db.q("select start_at, importance from eatzy_ai_db.event where type='FOOTBALL' order by start_at")
    ev["local"] = ev["start_at"] + pd.Timedelta(hours=7)
    match_day = {r.local.date(): (r.local.hour, int(r.importance)) for r in ev.itertuples()}
    observed = {}
    for scope, keys in (("football_restaurants", FOOTBALL_KEYS), ("control_com_g_com_b", ("com_g", "com_b"))):
        ratios = defaultdict(list)
        for rid, key in ids.items():
            if key not in keys:
                continue
            h = data.order_headers(rid)
            h = h[h["order_status"] == "DELIVERED"]
            cnt = h.groupby(["day", "hour"]).size()
            days = sorted(set(h["day"]))
            for dd, (kh, imp) in match_day.items():
                if dd not in set(days):
                    continue
                hrs = [x for x in range(kh - 1, kh + 3)]
                got = float(sum(cnt.get((dd, x), 0) for x in hrs))
                ref = [float(sum(cnt.get((d2, x), 0) for x in hrs)) for d2 in days if d2.weekday() == dd.weekday() and d2 not in match_day and abs((d2 - dd).days) <= 42]
                if len(ref) >= 2 and np.mean(ref) > 0:
                    ratios[imp].append((got, float(np.mean(ref))))
        observed[scope] = {str(imp): dict(matches=len(v), ratio=round(sum(a for a, _ in v) / sum(b for _, b in v), 3)) for imp, v in sorted(ratios.items())}
    return dict(forecast_ablation=ablation, observed_window_ratio=observed,
                hidden_truth=dict(uplift_by_importance=FOOTBALL_UPLIFT, note="Hệ số ẩn theo giờ ≈ 1 + mức tăng trên khung [-60,+120] phút; khung giờ đo [giờ đá-1h, giờ đá+2h] khớp một phần nên tỷ lệ quan sát thấp hơn mức tăng ẩn một chút"),
                schedule_note="Lịch bóng đá TỰ ĐẶT (source=SIMULATED), không phải lịch thật; 23 trận gồm 4 trận ngày thường.")


def masked_demand(ids: dict) -> dict:
    lost = db.q("select day, dish_id, sum(lost_qty) as lost from eatzy_sim_db.sim_lost_demand group by 1, 2")
    lost["day"] = pd.to_datetime(lost["day"]).dt.date
    lmap = {(d, i): float(q) for d, i, q in zip(lost["day"], lost["dish_id"], lost["lost"])}
    est = dict(all=defaultdict(list), s4=defaultdict(list))
    wape = {c: dict(raw=0.0, comp=0.0, y=0.0) for c in ("all_rows", "censored_rows", "tra_d_s4_fold")}
    for rid, key in ids.items():
        t_c = data.demand_table(rid, compensate=True)
        cen = t_c[t_c["censored"] == 1].copy()
        cen["truth"] = [r.qty + lmap.get((r.day, r.dish_id), 0.0) for r in cen.itertuples()]
        in_s4 = cen["day"].map(lambda d: date(2026, 9, 14) <= d <= date(2026, 9, 20) or date(2026, 10, 12) <= d <= date(2026, 10, 18))
        for scope, sub in (("all", cen), ("s4", cen[in_s4] if key == "tra_d" else cen.iloc[0:0])):
            if len(sub):
                est[scope]["n"].append(len(sub)); est[scope]["truth"].append(float(sub["truth"].sum()))
                est[scope]["mae_raw"].append(float((sub["truth"] - sub["qty"]).abs().sum())); est[scope]["mae_comp"].append(float((sub["truth"] - sub["demand"]).abs().sum()))
                est[scope]["bias_raw"].append(float((sub["qty"] - sub["truth"]).sum())); est[scope]["bias_comp"].append(float((sub["demand"] - sub["truth"]).sum()))
        # dự báo huấn luyện trên nhu cầu có bù / không bù, chấm với nhu cầu thật = bán + bị mất
        fc, aux = forecast._frame(rid, data.today() - timedelta(days=1), compensate=True)
        fr, _ = forecast._frame(rid, data.today() - timedelta(days=1), compensate=False)
        if fc is None:
            continue
        t = aux[0]
        qmap = {(d, i): q for d, i, q in zip(t["day"], t["dish_id"], t["qty"])}
        folds = list(_folds(fc))
        folds_r = list(_folds(fr))
        jobs = [(a, b, "all") for (a, b), _ in zip(folds, folds_r)]
        if key == "tra_d":
            hi = date(2026, 10, 18)
            jobs.append((fc[fc["day"] < date(2026, 10, 12)], fc[(fc["day"] >= date(2026, 10, 12)) & (fc["day"] <= hi)], "tra_d_s4_fold"))
        for tr, te, tag in jobs:
            if len(tr) < 200 or te.empty:
                continue
            tr_r = fr[fr["day"].isin(set(tr["day"]))]
            te_r = fr[fr["day"].isin(set(te["day"]))]  # mô hình không bù dùng đặc trưng roll7 tính từ doanh số thô
            pc = dict(zip(zip(te["day"], te["dish_id"]), forecast._pred(forecast._fit(tr), te)[1]))
            pr = dict(zip(zip(te_r["day"], te_r["dish_id"]), forecast._pred(forecast._fit(tr_r), te_r)[1]))
            keys = [k for k in pc if k in pr]
            truth = np.array([qmap.get(k, 0.0) + lmap.get(k, 0.0) for k in keys])
            cens = np.array([qmap.get(k, 0.0) < truth[i] for i, k in enumerate(keys)])
            a_c, a_r = np.array([pc[k] for k in keys]), np.array([pr[k] for k in keys])
            tags = [("tra_d_s4_fold", np.ones(len(keys), bool))] if tag == "tra_d_s4_fold" else [("all_rows", np.ones(len(keys), bool)), ("censored_rows", cens)]
            for name, mask in tags:
                wape[name]["raw"] += float(np.abs(truth - a_r)[mask].sum()); wape[name]["comp"] += float(np.abs(truth - a_c)[mask].sum()); wape[name]["y"] += float(truth[mask].sum())
    est_out = {}
    for scope, d in est.items():
        if d["n"]:
            tr_ = sum(d["truth"])
            est_out[scope] = dict(censored_cells=int(sum(d["n"])), true_demand=round(tr_), mae_per_cell_raw=round(sum(d["mae_raw"]) / sum(d["n"]), 2), mae_per_cell_compensated=round(sum(d["mae_comp"]) / sum(d["n"]), 2),
                                  bias_pct_raw=round(100 * sum(d["bias_raw"]) / tr_, 1), bias_pct_compensated=round(100 * sum(d["bias_comp"]) / tr_, 1))
    wape_out = {k: dict(wape_no_compensation=round(v["raw"] / v["y"], 4), wape_compensated=round(v["comp"] / v["y"], 4), relative_gain_pct=round(100 * (v["raw"] - v["comp"]) / v["raw"], 2)) for k, v in wape.items() if v["y"] > 0}
    return dict(estimation_on_stockout_cells=est_out, forecast_wape_vs_true_demand=wape_out,
                note="Nhu cầu thật = bán + nhu cầu bị mất (sim_lost_demand). Khách thấy hết món có thể đổi sang món khác nên nhu cầu thật của từng món là cận trên nhẹ.")


# --------------------------------------------------------------------------------------------- S11
def trend_s11(ids: dict) -> dict:
    sh = trends.weekly_shares(date(2026, 12, 8))
    cuts = list(_sundays(date(2026, 10, 4), date(2026, 12, 6)))
    track, false_labels = [], []
    first = {}
    for c in cuts:
        sub = sh[sh["week"].map(lambda w: w + timedelta(days=6) <= c)]
        res = trends.classify(sub)
        by = {r["dish_type"]: r for r in res}
        row = dict(cutoff=str(c), **{t: dict(label=by[t]["label"], z=by[t]["z"], rel_change=by[t]["rel_change"]) for t in ("ga_sot_cay", "ga_ran_truyen_thong") if t in by})
        track.append(row)
        for t, want in (("ga_sot_cay", "RISING"), ("ga_ran_truyen_thong", "DECLINING")):
            if t in by and by[t]["label"] == want and t not in first:
                first[t] = str(c)
        wrong = [dict(dish_type=r["dish_type"], label=r["label"], z=r["z"], rel_change=r["rel_change"]) for r in res
                 if r["label"] in ("RISING", "DECLINING") and r["dish_type"] not in ("ga_sot_cay", "ga_ran_truyen_thong")]
        false_labels.append(dict(cutoff=str(c), labels=wrong))
    types_tested = int(sum(1 for r in trends.classify(sh) if r["label"] != "NO_DATA"))
    # ma trận thực đơn tại Gà rán A trước và sau xu hướng
    ga = next(r for r, k in ids.items() if k == "ga_a")
    names = db.q("select name, dish_type from eatzy_restaurant_db.dishes where restaurant_id=:r and dish_type in ('ga_sot_cay','ga_ran_truyen_thong')", r=ga)
    mm = {}
    for tag, asof in (("2026-10-25", date(2026, 10, 25)), ("2026-12-06", date(2026, 12, 6))):
        m = menu.matrix(ga, 28, asof=asof)
        mm[tag] = [dict(name=x["name"], cls=x["cls"], mix=x["mix"], qty=x["qty"]) for x in m["items"] if x["name"] in set(names["name"])]
    return dict(first_label_cutoff=first, per_cutoff=track, false_labels=false_labels, dish_types_tested=types_tested,
                menu_matrix_ga_a=mm,
                hidden_truth="từ 26/10, độ hấp dẫn (logit) ga_sot_cay +0,5 và ga_ran_truyen_thong −0,4 tăng dần tuyến tính trong 6 tuần; chỉ Gà rán A bán hai loại này nên 'toàn khu' thực ra là 1 quán",
                caveat="Tỷ trọng trong 1 quán, không phải 12 quán như thiết kế; chưa có hai quán nền bắt đầu bán gà sốt cay ngày 02/11.")


# --------------------------------------------------------------------------------------------- S12, S13
def hours_s12_s13(ids: dict) -> dict:
    key2id = {v: k for k, v in ids.items()}
    out = {}
    cb = hours.analyze(key2id["com_b"])
    out["S12_com_b"] = dict(missed=cb["missed"], expected="khung 21-23 giờ, thứ Sáu (dow=4) và thứ Bảy (dow=5) nổi nhất",
                            top_in_expected=sum(1 for x in cb["missed"] if x["hour"] in (21, 22, 23) and x["dow"] in (4, 5)), n_listed=len(cb["missed"]))
    cg = hours.analyze(key2id["com_g"])
    out["S13_com_g"] = dict(low_hours=cg["low_hours"], expected="giờ 14 và 15", flagged_hours=[x["hour"] for x in cg["low_hours"]],
                            hit_14_15=sorted({x["hour"] for x in cg["low_hours"]} & {14, 15}))
    others = {}
    for rid, key in ids.items():
        if key in ("com_b", "com_g"):
            continue
        r = hours.analyze(rid)
        others[key] = dict(missed=len(r["missed"]), low_hours=[x["hour"] for x in r["low_hours"]], top_missed=r["missed"][:2])
    out["other_restaurants_no_ground_truth"] = others
    out["note"] = "Quán khác không có đáp án về giờ lỗ hay nhu cầu bỏ lỡ nên không chấm đúng/sai; số cảnh báo chỉ để xem mức ồn."
    return out


def run_all() -> dict:
    ids = _rests()
    return dict(shrinkage=shrinkage(ids), football_s10=football(ids), masked_demand_s4=masked_demand(ids), trend_s11=trend_s11(ids), hours_s12_s13=hours_s12_s13(ids))
