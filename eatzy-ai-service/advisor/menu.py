"""Menu engineering (Kasavana-Smith) và gợi ý combo bằng luật kết hợp (độ nâng, lift)."""
from collections import Counter
from datetime import timedelta
from itertools import combinations

import pandas as pd

from . import data


def matrix(rid: int, days: int = 28, asof=None) -> dict:
    """asof: tính như thể hôm nay là ngày đó (dùng khi đánh giá theo thời gian); mặc định là hôm nay."""
    end = asof or data.today()
    since = end - timedelta(days=days)
    it = data.order_items(rid, since)
    it = it[it["day"] <= end]
    ds = data.dishes(rid).set_index("dish_id")
    if it.empty:
        return dict(items=[])
    g = it.groupby("dish_id").agg(qty=("quantity", "sum"), price=("price_at_purchase", "mean")).join(ds[["name", "cost_price"]])
    g["cm"] = g["price"] - g["cost_price"].fillna(g["price"] * .35)
    g["mix"] = g["qty"] / g["qty"].sum()
    thr_pop = 0.7 / len(g)
    avg_cm = float((g["cm"] * g["qty"]).sum() / g["qty"].sum())
    out = []
    for did, r in g.iterrows():
        hi_pop, hi_cm = r["mix"] >= thr_pop, r["cm"] >= avg_cm
        cls = {(True, True): "Star", (True, False): "Plowhorse", (False, True): "Puzzle", (False, False): "Dog"}[(hi_pop, hi_cm)]
        tip = {"Star": "Giữ chất lượng, đặt vị trí nổi bật", "Plowhorse": "Bán chạy nhưng lãi mỏng: giảm giá vốn hoặc tăng giá nhẹ nếu khách không nhạy với giá",
               "Puzzle": "Lãi cao nhưng ít người gọi: đưa lên đầu menu, ghép combo", "Dog": "Lãi thấp, ít người gọi: cân nhắc bỏ hoặc thay món"}[cls]
        out.append(dict(dish_id=int(did), name=r["name"], qty=int(r["qty"]), mix=round(float(r["mix"]), 4), contribution_margin=round(float(r["cm"])), cls=cls, tip=tip))
    return dict(thresholds=dict(popularity=round(thr_pop, 4), avg_cm=round(avg_cm)), items=sorted(out, key=lambda x: -x["qty"]))


def combos(rid: int, days: int = 56, min_support: float = 0.01, top: int = 5, min_lift: float = 1.2) -> list[dict]:
    it = data.order_items(rid, data.today() - timedelta(days=days))
    names = data.dishes(rid).set_index("dish_id")["name"]
    baskets = it.groupby("order_id")["dish_id"].apply(lambda s: sorted(set(s)))
    n = len(baskets)
    if n == 0:
        return []
    single, pair = Counter(), Counter()
    for b in baskets:
        single.update(b)
        pair.update(combinations(b, 2))
    out = []
    for (a, b), c in pair.items():
        sup = c / n
        if sup < min_support:
            continue
        lift = sup / ((single[a] / n) * (single[b] / n))
        if lift < min_lift:  # lift <= 1: hai món không đi cùng nhau hơn ngẫu nhiên, không phải gợi ý combo
            continue
        out.append(dict(items=[names.get(a), names.get(b)], dish_ids=[int(a), int(b)], support=round(sup, 4), confidence=round(c / single[a], 3), lift=round(lift, 2)))
    return sorted(out, key=lambda x: -x["lift"])[:top]
