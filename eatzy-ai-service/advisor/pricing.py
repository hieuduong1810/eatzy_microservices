"""Độ co giãn giá và đề xuất khuyến mãi (docs/ai-advisor/07). Chỉ đề xuất theo món/khung giờ, áp như nhau cho mọi khách."""
import numpy as np
import pandas as pd
import statsmodels.api as sm

from . import calendar as cal, data, forecast, weather

LEVELS = (5, 10, 15, 20, 25)


def elasticities(rid: int) -> pd.DataFrame:
    """ln(q+1) = a_dish + ε_nhóm·ln(p/p_ref) + thứ + mưa. ε theo nhóm loại món (gộp, có hiệu ứng cố định theo món);
    món có ≥2 mức giá, mỗi mức ≥7 ngày thì ước lượng riêng. Khoảng tin cậy 90%; không đủ biến động giá thì ghi rõ."""
    t = data.demand_table(rid)
    if t.empty:
        return pd.DataFrame()
    t = t.dropna(subset=["price"]).copy()
    t["ref"] = t.groupby("dish_id")["price"].transform("median")
    t["lp"] = np.log(t["price"] / t["ref"])
    t["ly"] = np.log(t["demand"] + 1)
    t["dow"] = [d.weekday() for d in t["day"]]
    wx = weather.daily(weather.history(t["day"].min(), t["day"].max()))
    t = t.merge(wx[["day", "rain_mm"]], on="day", how="left").fillna({"rain_mm": 0})
    camps = data.campaigns(rid)
    t["promo"] = [float(((camps["start_day"] <= d) & (camps["end_day"] >= d)).any()) for d in t["day"]]
    t["trend"] = [(d - t["day"].min()).days / 30.0 for d in t["day"]]  # kiểm soát xu hướng dài hạn
    out = []
    price_levels = t.groupby("dish_id")["price"].apply(lambda s: s.round(-2).value_counts().loc[lambda v: v >= 7].shape[0])
    for gname, g in t.groupby("dish_type"):
        # gộp theo nhóm chỉ dùng món có biến động giá
        var = g.groupby("dish_id")["lp"].std().fillna(0)
        gv = g[g["dish_id"].isin(var[var > 0.02].index)]
        eps_g, lo_g, hi_g, n_g = np.nan, np.nan, np.nan, 0
        if gv["dish_id"].nunique() >= 1 and len(gv) >= 40:
            X = pd.concat([gv[["lp", "rain_mm", "promo", "trend"]], pd.get_dummies(gv["dish_id"], prefix="d", drop_first=False, dtype=float),
                           pd.get_dummies(gv["dow"], prefix="w", drop_first=True, dtype=float)], axis=1)
            try:
                m = sm.OLS(gv["ly"].values, X.values.astype(float)).fit(cov_type="HC1")
                eps_g, (lo_g, hi_g) = m.params[0], m.conf_int(alpha=0.10)[0]
                n_g = int(len(gv))
            except Exception:
                pass
        for dish_id, d in g.groupby("dish_id"):
            own = None
            if price_levels.get(dish_id, 0) >= 2:
                X = sm.add_constant(pd.concat([d[["lp", "rain_mm", "promo", "trend"]], pd.get_dummies(d["dow"], prefix="w", drop_first=True, dtype=float)], axis=1).astype(float))
                try:
                    m = sm.OLS(d["ly"].values, X.values).fit(cov_type="HC1")
                    own = (m.params[1], *m.conf_int(alpha=0.10)[1])
                except Exception:
                    own = None
            if own is not None and (own[2] - own[1]) < 2.0:
                e, lo, hi, method = own[0], own[1], own[2], "own"
            elif not np.isnan(eps_g):
                e, lo, hi, method = eps_g, lo_g, hi_g, "group"
            else:
                e, lo, hi, method = np.nan, np.nan, np.nan, "none"
            enough = (not np.isnan(e)) and (hi < 0) and (hi - lo) <= 1.5
            out.append(dict(dish_id=int(dish_id), name=d["name"].iloc[0], dish_type=gname, epsilon=None if np.isnan(e) else round(float(e), 2),
                            ci_low=None if np.isnan(lo) else round(float(lo), 2), ci_high=None if np.isnan(hi) else round(float(hi), 2), method=method,
                            n_price_levels=int(price_levels.get(dish_id, 0)), reliable=bool(enough),
                            note=None if enough else "Chưa đủ dữ liệu để kết luận về giá món này"))
    return pd.DataFrame(out)


def promo_ideas(rid: int, fc: pd.DataFrame | None = None, min_margin: float = 0.15, max_disc: int = 25) -> list[dict]:
    """ΔProfit = q(a)(p(1-d)-c) − q_base(p-c), q(a) = q_base (1-d)^ε. Chỉ đề xuất khi cận dưới (ε ít co giãn nhất trong khoảng tin cậy) vẫn ≥ 0."""
    el = elasticities(rid)
    fc = forecast.predict(rid, horizon=3) if fc is None else fc
    if el.empty or fc.empty:
        return []
    m = fc.merge(el, on="dish_id", suffixes=("", "_e"))
    ideas = []
    hist = data.demand_table(rid)
    avg7 = hist.groupby("dish_id").apply(lambda g: g.sort_values("day")["demand"].tail(14).mean())
    for _, r in m.iterrows():
        if not r["reliable"] or r["perishability"] == "LOW" and r["epsilon"] > -1:
            continue
        base = r["q50"]
        if base >= 1.2 * avg7.get(r["dish_id"], base):  # nhu cầu đã cao (mưa, lễ...): giữ giá
            continue
        best = None
        for d in LEVELS:
            if d > max_disc:
                continue
            f = 1 - d / 100.0
            if (r["price"] * f - r["cost"]) / (r["price"] * f) < min_margin:
                continue
            def dp(eps):
                return base * f ** eps * (r["price"] * f - r["cost"]) - base * (r["price"] - r["cost"])
            mid, worst = dp(r["epsilon"]), min(dp(r["ci_low"]), dp(r["ci_high"]))
            if worst >= 0 and (best is None or mid > best["delta_profit"]):
                best = dict(discount_pct=d, delta_profit=round(float(mid)), delta_profit_worst=round(float(worst)), extra_qty=round(float(base * f ** r["epsilon"] - base), 1))
        if best:
            ideas.append(dict(dish_id=int(r["dish_id"]), name=r["name"], date=str(r["date"]), epsilon=r["epsilon"], ci=[r["ci_low"], r["ci_high"]], method=r["method"], base_qty=round(float(base), 1), **best))
    ideas.sort(key=lambda x: -x["delta_profit"])
    seen, out = set(), []
    for i in ideas:  # mỗi món một đề xuất (ngày gần nhất)
        if i["dish_id"] not in seen:
            seen.add(i["dish_id"])
            out.append(i)
    return out[:5]
