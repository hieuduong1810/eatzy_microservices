"""Dự báo nhu cầu theo món (LightGBM phân vị) và số lượng chuẩn bị tối ưu (newsvendor)."""
from datetime import date, datetime, timedelta

import lightgbm as lgb
import numpy as np
import pandas as pd
from scipy import stats

from . import calendar as cal, config, data, db, weather

QS = (0.1, 0.5, 0.9)
FEATS = ["dish_code", "dow", "dom", "is_holiday", "is_shopping", "is_lunar", "is_exam", "early_month", "rain_mm", "rain_hours", "tmax", "app_max",
         "price_ratio", "promo", "roll7", "roll_dow", "match_imp"]
_cache: dict = {}


def _frame(rid: int, upto: date, compensate: bool = True):
    t = data.demand_table(rid, compensate=compensate)
    if t.empty:
        return None, None
    wx = weather.daily(weather.history(t["day"].min(), upto))
    camps = data.campaigns(rid)
    codes = {d: i for i, d in enumerate(sorted(t["dish_id"].unique()))}
    rows = []
    for dish_id, g in t.sort_values("day").groupby("dish_id"):
        g = g.set_index("day")
        ref = float(g["price"].dropna().median()) if g["price"].notna().any() else float(g["price_now"].iloc[0])
        dem = g["demand"]
        for d in g.index:
            hist = dem[dem.index < d]
            same = hist[[(d - x).days % 7 == 0 for x in hist.index]].tail(4)
            rows.append(dict(day=d, dish_id=dish_id, dish_code=codes[dish_id], demand=float(g.loc[d, "demand"]),
                             price_ratio=float(g.loc[d, "price"] / ref) if pd.notna(g.loc[d, "price"]) else 1.0,
                             roll7=float(hist.tail(7).mean()) if len(hist) else np.nan, roll_dow=float(same.mean()) if len(same) else np.nan))
    f = pd.DataFrame(rows).dropna(subset=["roll7"])
    cf = pd.DataFrame([cal.features(d) for d in f["day"]])
    f = pd.concat([f.reset_index(drop=True), cf], axis=1).merge(wx, on="day", how="left")
    f["promo"] = [int(((camps["start_day"] <= d) & (camps["end_day"] >= d)).any()) for d in f["day"]]
    f["roll_dow"] = f["roll_dow"].fillna(f["roll7"])
    return f, (t, codes)


def _fit(train: pd.DataFrame):
    """Mô hình đếm: LightGBM Poisson cho kỳ vọng; độ phân tán (negative binomial) ước lượng trên 21 ngày cuối của tập huấn luyện, nhờ đó khoảng dự báo hiệu chuẩn tốt với dữ liệu ít."""
    def mk():
        return lgb.LGBMRegressor(objective="poisson", n_estimators=300, learning_rate=0.04, num_leaves=15, min_child_samples=12, subsample=0.8,
                                 subsample_freq=1, colsample_bytree=0.9, verbose=-1)
    alpha = 0.1
    days = sorted(train["day"].unique())
    if len(days) > 50:
        cut = days[-21]
        a, b = train[train["day"] <= cut], train[train["day"] > cut]
        m0 = mk().fit(a[FEATS], a["demand"], categorical_feature=["dish_code"])
        mu = np.maximum(m0.predict(b[FEATS]), 0.1)
        y = b["demand"].values
        alpha = float(max(((y - mu) ** 2 - mu).sum() / (mu ** 2).sum(), 0.01))
    return mk().fit(train[FEATS], train["demand"], categorical_feature=["dish_code"]), alpha


def _pred(models, x):
    m, alpha = models
    mu = np.maximum(m.predict(x[FEATS]), 0.05)
    r = 1.0 / alpha
    return np.vstack([stats.nbinom.ppf(a, r, r / (r + mu)) for a in QS]).astype(float)


def evaluate(rid: int, holdout_days: int = 14) -> dict:
    """Đo trên 14 ngày cuối (chia theo thời gian): so với trung bình 7 ngày và với chính sách baseline của chủ quán (open_qty)."""
    f, aux = _frame(rid, data.today() - timedelta(days=1))
    if f is None:
        return {}
    cut = f["day"].max() - timedelta(days=holdout_days)
    tr, te = f[f["day"] <= cut], f[f["day"] > cut]
    if len(tr) < 200 or te.empty:
        return {}
    p = _pred(_fit(tr), te)
    y = te["demand"].values
    wape = lambda yhat: float(np.abs(y - yhat).sum() / max(y.sum(), 1e-9))
    pin = lambda yhat, a: float(np.mean(np.maximum(a * (y - yhat), (a - 1) * (y - yhat))))
    res = dict(n=int(len(te)), wape_model=wape(p[1]), wape_roll7=wape(te["roll7"].values), wape_roll_dow=wape(te["roll_dow"].values),
               pinball50_model=pin(p[1], .5), pinball50_roll7=pin(te["roll7"].values, .5), coverage_80=float(((y >= p[0]) & (y <= p[2])).mean()))
    db.run(f"delete from {config.AI_SCHEMA}.model_metric where restaurant_id=:r and model='demand_lgbm'", r=rid)
    for k, v in res.items():
        if k != "n":
            db.run(f"insert into {config.AI_SCHEMA}.model_metric(restaurant_id,model,metric,value,n,created_at) values(:r,'demand_lgbm',:m,:v,:n,now())", r=rid, m=k, v=v, n=res["n"])
    return res


def _quantile_fn(q10, q50, q90):
    """Hàm phân vị gần đúng nội suy từ ba phân vị; đuôi ngoại suy tuyến tính, chặn ở 0."""
    xs = np.array([0.02, 0.1, 0.5, 0.9, 0.98])
    lo_slope, hi_slope = (q50 - q10) / 0.4, (q90 - q50) / 0.4
    ys = np.array([max(q10 - lo_slope * 0.08, 0), q10, q50, q90, q90 + hi_slope * 0.08])
    return lambda u: np.interp(u, xs, ys)


def newsvendor(q10, q50, q90, price, cost, salvage):
    cu = max(price - cost, 1.0)
    co = max(cost * (1 - (salvage or 0)), 1.0)
    cr = cu / (cu + co)
    return float(_quantile_fn(q10, q50, q90)(cr)), cu, co, cr


def expected_profit(q, q10, q50, q90, cu, co, n=400):
    u = (np.arange(n) + .5) / n
    d = _quantile_fn(q10, q50, q90)(u)
    return float(np.mean(cu * np.minimum(d, q) - co * np.maximum(q - d, 0)))


def predict(rid: int, target: date | None = None, horizon: int = 3) -> pd.DataFrame:
    asof = data.today()
    key = (rid, asof)
    if key not in _cache:
        f, aux = _frame(rid, asof - timedelta(days=1))
        if f is None:
            return pd.DataFrame()
        _cache[key] = (f, _fit(f), aux)
    f, models, (t, codes) = _cache[key]
    fc = weather.daily(weather.forecast(horizon + 3))
    camps = data.campaigns(rid)
    rows = []
    days = [asof + timedelta(days=i) for i in range(horizon)] if target is None else [target]
    for dish_id, g in t.sort_values("day").groupby("dish_id"):
        g = g.set_index("day")
        dem = g["demand"]
        info = g.iloc[-1]
        for d in days:
            same = dem[[(d - x).days % 7 == 0 for x in dem.index]].tail(4)
            w = fc[fc["day"] == d]
            x = dict(dish_code=codes[dish_id], price_ratio=float(info["price_now"] / (g["price"].dropna().median() if g["price"].notna().any() else info["price_now"])),
                     promo=int(((camps["start_day"] <= d) & (camps["end_day"] >= d)).any()), roll7=float(dem.tail(7).mean()),
                     roll_dow=float(same.mean()) if len(same) else float(dem.tail(7).mean()), **cal.features(d),
                     rain_mm=float(w["rain_mm"].iloc[0]) if len(w) else 0.0, rain_hours=float(w["rain_hours"].iloc[0]) if len(w) else 0.0,
                     tmax=float(w["tmax"].iloc[0]) if len(w) else 32.0, app_max=float(w["app_max"].iloc[0]) if len(w) else 35.0)
            p = _pred(models, pd.DataFrame([x]))[:, 0]
            q10, q50, q90 = (float(v) for v in p)
            price, cost = float(info["price_now"]), float(info["cost_price"] or info["price_now"] * .35)
            rec, cu, co, cr = newsvendor(q10, q50, q90, price, cost, float(info["salvage_rate"] or 0))
            base_qty = float(g["qty"].tail(7).mean() * 1.1) if info["perishability"] != "LOW" else None
            rows.append(dict(date=d, dish_id=int(dish_id), name=info["name"], perishability=info["perishability"], price=price, cost=cost, q10=q10, q50=q50, q90=q90,
                             recommended_qty=int(np.ceil(rec)) if info["perishability"] != "LOW" else None, baseline_qty=round(base_qty, 1) if base_qty else None,
                             critical_ratio=cr, exp_profit_gain=(expected_profit(np.ceil(rec), q10, q50, q90, cu, co) - expected_profit(base_qty, q10, q50, q90, cu, co))
                             if base_qty else None, rain_mm=x["rain_mm"], tmax=x["tmax"]))
    return pd.DataFrame(rows)
