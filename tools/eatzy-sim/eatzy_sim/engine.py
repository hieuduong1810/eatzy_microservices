"""Vòng mô phỏng theo ngày/giờ (docs/ai-advisor/03 mục 4-6, 15). Sinh dữ liệu trong bộ nhớ, loader ghi xuống DB."""
import math
from collections import defaultdict
from datetime import date, datetime, timedelta

import numpy as np

from . import config, scenarios, texts, world
from .calendar import calendar_factor

ASPECT_BASE = {("TASTE", "BLAND"): .015, ("TASTE", "TOO_SPICY"): .004, ("PACKAGING", "SAUCE_SPILL"): .012, ("PACKAGING", "BOX_DAMAGED"): .006,
               ("DELIVERY", "COLD_FOOD"): .010, ("PORTION", "SMALL"): .012, ("PRICE", "EXPENSIVE"): .012, ("SERVICE", "RUDE"): .005,
               ("FRESHNESS", "NOT_FRESH"): .006, ("WRONG_ITEM", "MISSING_ITEM"): .010, ("HYGIENE", "DIRTY"): .002}
# vài quán có "điểm yếu" kéo dài riêng để dữ liệu có chuyện thật (không phải sự cố tạm)
CHRONIC = {"pizza_e": {("DELIVERY", "COLD_FOOD"): .06}, "an_h": {("PORTION", "SMALL"): .08}, "tra_f": {("SERVICE", "RUDE"): .05}}
ISSUE_CODE = {"PACKAGING": "SAUCE_SPILL", "TASTE": "BLAND", "DELIVERY": "LATE", "SERVICE": "RUDE", "TOO_SALTY": "TOO_SALTY"}


def hav(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    x = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 12742 * math.asin(math.sqrt(x))


def window(h, o_min, c_min):
    """Phần phút trong giờ h mà quán mở cửa: (lo, hi) tính từ đầu giờ."""
    a, b = h * 60, h * 60 + 60
    if c_min > o_min:
        return max(a, o_min) - a, min(b, c_min) - a
    w1 = (max(a, o_min) - a, b - a)
    w2 = (0, min(b, c_min) - a)
    return w1 if (w1[1] - w1[0]) >= (w2[1] - w2[0]) else w2


def tm(s):
    h, m = s.split(":")
    return int(h) * 60 + int(m)


class Sim:
    def __init__(self, seed=config.SEED):
        self.rng = np.random.default_rng(seed)
        self.R = []          # quán
        self.dishes = {}     # rid -> list dish dict
        self.customers = []
        self.drivers = []
        self.build()

    # ------------------------------------------------------------------ world
    def build(self):
        rng = self.rng
        did = 0
        for idx, (rid, name, typ, cluster, B, q, tone) in enumerate(world.RESTAURANTS):
            lat, lon = world.CLUSTERS[cluster]
            r = dict(id=idx + 1, key=rid, name=name, type=typ, cluster=cluster, B=B * config.SCALE, quality=q, tone=tone,
                     lat=lat + rng.normal(0, .0025), lon=lon + rng.normal(0, .0025), open=world.HOURS[typ])
            if rid == "com_b":
                r["open"] = ("10:00", "21:00")  # S12: quán đóng 21:00 dù khách còn tìm
            r["curve"] = world.hour_curve(typ).copy()
            if rid == "com_g":  # S13: khung 14-16 gần như không có đơn
                r["curve"][14:16] = 0.0008
            self.R.append(r)
            subset = {"pizza_e": lambda d: d["dtype"] in ("pizza", "ga_phomai", "phu", "drink"),
                      "ga_a": lambda d: d["dtype"] != "pizza",
                      "com_g": lambda d: d["dtype"] != "com_ca",
                      "an_h": lambda d: d["dtype"] != "khoai",
                      "tra_f": lambda d: d["name"] != "Sinh tố bơ",
                      "pho_d": lambda d: d["cat"] in ("Phở", "Món thêm")}.get(rid, lambda d: True)
            ds = []
            for d in world.DISHES[typ]:
                if not subset(d):
                    continue
                did += 1
                x = dict(d)
                x.update(id=did, rid=r["id"], price0=d["price"], cost=round(d["price"] * d["cost"] * rng.uniform(.95, 1.05) / 100) * 100)
                ds.append(x)
            self.dishes[r["id"]] = ds
            r["share0"] = np.array([x["pop"] for x in ds]) / sum(x["pop"] for x in ds)
        # giá thay đổi lịch sử: 30% món có 1 lần đổi giá; S2 thêm tăng giá món đặc trưng
        self.price_hist = []  # (dish_id, from_date, price)
        start = date.fromisoformat(config.START)
        for r in self.R:
            for d in self.dishes[r["id"]]:
                d["changes"] = []
                if rng.random() < .30:
                    when = start + timedelta(days=int(rng.integers(12, 85)))
                    f = rng.choice([1.05, 1.08, 1.10, 1.15, .95, .92])
                    d["changes"].append((when, round(d["price0"] * f / 500) * 500))
                if r["key"] == "com_b" and d["name"] == "Cơm sườn nướng":  # S2
                    d["changes"] = [(date(2026, 10, 20), round(d["price0"] * 1.15 / 500) * 500)]
                for when, p in d["changes"]:
                    self.price_hist.append((d["id"], when, p))
        # khách hàng
        names_f = ["Nguyễn", "Trần", "Lê", "Phạm", "Hoàng", "Huỳnh", "Phan", "Vũ", "Võ", "Đặng", "Bùi", "Đỗ", "Hồ", "Ngô", "Dương", "Lý"]
        mid = ["Văn", "Thị", "Minh", "Ngọc", "Quốc", "Thanh", "Hữu", "Gia", "Anh", "Đức", "Kim", "Bảo", "Thu", "Hồng"]
        last = ["An", "Bình", "Châu", "Dũng", "Giang", "Hà", "Hải", "Hiếu", "Hoa", "Huy", "Khoa", "Lan", "Linh", "Long", "Mai", "My", "Nam", "Nhi",
                "Phong", "Phúc", "Quân", "Quyên", "Sơn", "Thảo", "Trang", "Trâm", "Tuấn", "Uyên", "Vy", "Yến"]
        groups = rng.choice(["student", "office", "family"], size=config.N_CUSTOMERS, p=[.6, .3, .1])
        cl_names = list(world.CLUSTERS)
        for i in range(config.N_CUSTOMERS):
            g = str(groups[i])
            cl = cl_names[int(rng.integers(0, 5))]
            lat, lon = world.CLUSTERS[cl]
            nm = f"{rng.choice(names_f)} {rng.choice(mid)} {rng.choice(last)}"
            self.customers.append(dict(idx=i, group=g, cluster=cl, lat=lat + rng.normal(0, .004), lon=lon + rng.normal(0, .004), name=nm,
                                       weight=float(rng.lognormal(0, .8)), rev=float(np.clip(rng.lognormal(-.2, .5), .3, 2.2)),
                                       age=int(rng.integers(18, 24) if g == "student" else rng.integers(24, 50)), male=bool(rng.random() < .5)))
        for i in range(config.N_DRIVERS):
            self.drivers.append(dict(idx=i, name=f"{rng.choice(names_f)} {rng.choice(mid)} {rng.choice(last)}",
                                     veh=str(rng.choice(["Honda Wave", "Yamaha Sirius", "Honda Vision", "Honda Air Blade"]))))
        # nhóm khách theo (group, cluster) để chọn nhanh
        self.pool = defaultdict(list)
        for c in self.customers:
            self.pool[(c["group"], c["cluster"])].append(c)
            self.pool[(c["group"], None)].append(c)
        self.pw = {k: np.cumsum([c["weight"] for c in v]) for k, v in self.pool.items()}
        # nguyên liệu và định mức
        self.ing = {}   # rid -> {name: dict}
        iid = 0
        for r in self.R:
            self.ing[r["id"]] = {}
            used = {n for d in self.dishes[r["id"]] for n in d["bom"]}
            for n, (unit, uc, shelf, pack, minq, sup) in world.ING[r["type"]].items():
                if n in used:
                    iid += 1
                    self.ing[r["id"]][n] = dict(id=iid, name=n, unit=unit, unit_cost=uc, shelf=shelf, pack=pack, minq=minq, sup=sup, rid=r["id"])
        self.true_bom = {}
        for r in self.R:
            for d in self.dishes[r["id"]]:
                for n, q in d["bom"].items():
                    self.true_bom[(d["id"], self.ing[r["id"]][n]["id"])] = q * float(rng.uniform(.9, 1.1))

    # ------------------------------------------------------------------ helpers
    def dish_price(self, d, day, hour):
        p = d["price0"]
        for when, np_ in d["changes"]:
            if day >= when:
                p = np_
        key = self.R[d["rid"] - 1]["key"]
        if key in ("tra_d", "tra_e") and 14 <= hour < 16 and d["dtype"] in ("tra_sua", "tra_trai_cay", "sinh_to") and day >= date(2026, 9, 21):
            p = round(p * .85 / 500) * 500  # happy hour 14-16h
        return p

    def campaigns(self):
        """2-3 chiến dịch voucher mỗi quán."""
        rng = self.rng
        out = []
        for r in self.R:
            for k in range(int(rng.integers(2, 4))):
                s = date.fromisoformat(config.START) + timedelta(days=int(rng.integers(5, 85)))
                pct = int(rng.choice([10, 15, 20, 25]))
                out.append(dict(rid=r["id"], code=f"{r['key'].upper().replace('_', '')}{pct}K{k + 1}", start=s,
                                end=s + timedelta(days=int(rng.integers(5, 10))), pct=pct,
                                min=int(rng.choice([60000, 80000, 100000])), cap=int(rng.choice([20000, 30000, 40000]))))
        return out

    def utc(self, d, h, m):
        return datetime(d.year, d.month, d.day, h, m) - timedelta(hours=config.TZ_OFFSET_H)

    # ------------------------------------------------------------------ main loop
    def run(self, start: date, end: date, weather: dict):
        rng = self.rng
        o = defaultdict(list)
        self.out = o
        camps = self.campaigns()
        o["campaigns"] = camps
        camp_by = defaultdict(list)
        for c in camps:
            camp_by[c["rid"]].append(c)
        oid = itemid = 0
        sold_hist = {r["id"]: defaultdict(list) for r in self.R}
        rating_hist = {r["id"]: [] for r in self.R}
        ing_state = {r["id"]: {n["id"]: dict(true=0.0, sys=0.0, hist=[], pend=[]) for n in self.ing[r["id"]].values()} for r in self.R}
        for r in self.R:  # tồn đầu kỳ
            for n in self.ing[r["id"]].values():
                q = float(max(n["minq"], n["pack"]))
                ing_state[r["id"]][n["id"]]["true"] = ing_state[r["id"]][n["id"]]["sys"] = q
                o["stock_tx"].append(dict(restaurant_id=r["id"], ingredient_id=n["id"], type="RECEIPT", qty=q, unit_cost=n["unit_cost"],
                                          ts=self.utc(start, 6, 0), note="Tồn đầu kỳ", created_by=None, source_order_id=None))
        day = start
        while day <= end:
            dow = day.weekday()
            for r in self.R:
                rid = r["id"]
                ds = self.dishes[rid]
                o_min, c_min = tm(r["open"][0]), tm(r["open"][1])
                overnight = c_min <= o_min
                # tồn đầu ngày theo chính sách baseline của chủ quán (file 03, 4.4)
                stock = {}
                for k, d in enumerate(ds):
                    hist = sold_hist[rid][d["id"]][-7:]
                    exp = float(np.mean(hist)) if hist else r["B"] * r["share0"][k] * 1.15
                    q = int(math.ceil(exp * 1.1 * rng.uniform(.9, 1.1))) if d["perish"] != "LOW" else 999
                    stock[d["id"]] = max(q, 4)
                open_qty = dict(stock)
                soldout_hour = {}
                sold_today = defaultdict(int)
                lost_today = defaultdict(int)
                rating14 = [x[1] for x in rating_hist[rid] if (day - x[0]).days <= 14]
                rep = float(np.clip((np.mean(rating14) / 4.3) ** 2.5, .6, 1.15)) if len(rating14) >= 8 else 1.0
                camps_today = [c for c in camp_by[rid] if c["start"] <= day <= c["end"]]
                promo_pct = max([c["pct"] for c in camps_today], default=0)
                avg_eps = float(np.mean([d["eps"] for d in ds]))
                cap_h = r["B"] * float(r["curve"].max()) * 1.2
                wxm = world.WX[r["type"]]
                for h in range(24):
                    lo, hi = window(h, o_min, c_min)
                    frac = max(0, hi - lo) / 60.0
                    w = weather.get((day, h), dict(temp=28, app=30, rain=0, rh=70, code=0))
                    if w["rain"] > 2.5:
                        wx = wxm[1]
                    elif w["rain"] > .5:
                        wx = wxm[0]
                    elif w["app"] >= 33:
                        wx = wxm[2]
                    elif w["temp"] <= 25:
                        wx = wxm[3]
                    else:
                        wx = 1.0
                    sc = scenarios.effects(r["key"], day, h)
                    base_rate = r["B"] * float(r["curve"][h]) * world.DOW[r["type"]][dow]
                    views_mult = 1.0
                    if r["key"] == "com_b" and 21 <= h <= 23:  # S12
                        views_mult = 9.0 if dow in (4, 5) else 3.0
                    views = int(rng.poisson(max(base_rate * 9 * views_mult + (3 if 8 <= h <= 22 else .5), .2)))
                    if frac <= 0:
                        o["browse"].append((rid, day, h, views, 0, 0))
                        continue
                    promo_f = (1 - promo_pct / 100) ** avg_eps if promo_pct else 1.0
                    if r["key"] in ("tra_d", "tra_e") and 14 <= h < 16 and day >= date(2026, 9, 21):
                        promo_f *= 1.12
                    lam = (r["B"] * frac * float(r["curve"][h]) * world.DOW[r["type"]][dow] * calendar_factor(day, r["type"]) * wx * rep
                           * promo_f * sc["order_mult"])
                    n = int(rng.poisson(lam * rng.gamma(8, 1 / 8)))
                    if n == 0:
                        o["browse"].append((rid, day, h, views, 0, 1))
                        continue
                    n_before = len(o["orders"])
                    overload = max(0.0, n / max(cap_h, 1e-6) - 1.0)
                    U = []
                    for d in ds:
                        pr = self.dish_price(d, day, h)
                        aff = d["aff"]
                        wxa = aff[1] if w["rain"] > .5 else (aff[0] if w["app"] >= 33 else (aff[2] if w["temp"] <= 25 else 0))
                        u = math.log(d["pop"]) + wxa * 3 + d["eps"] * math.log(pr / d["price0"])
                        if d["dtype"] in ("ga_sot_cay", "ga_ran_truyen_thong") and day >= date(2026, 10, 26):  # S11
                            wk = min(6.0, (day - date(2026, 10, 26)).days / 7.0)
                            u += (.5 if d["dtype"] == "ga_sot_cay" else -.4) * wk / 6.0
                        U.append(u)
                    P = np.exp(np.array(U) - max(U))
                    P /= P.sum()
                    heavy = w["rain"] > 2.5
                    for _ in range(n):
                        gprob = {"student": .5, "office": .3, "family": .2}
                        if 11 <= h <= 13:
                            gprob = {"student": .4, "office": .5, "family": .1}
                        elif h >= 21 or h <= 2:
                            gprob = {"student": .85, "office": .1, "family": .05}
                        elif dow >= 5 and 17 <= h <= 21:
                            gprob = {"student": .4, "office": .2, "family": .4}
                        g = str(rng.choice(list(gprob), p=list(gprob.values())))
                        key = (g, r["cluster"]) if (rng.random() < .65 and (g, r["cluster"]) in self.pool) else (g, None)
                        cw = self.pw[key]
                        cust = self.pool[key][min(int(np.searchsorted(cw, rng.random() * cw[-1])), len(cw) - 1)]
                        nitems = 1 + int(rng.poisson(.6)) + (1 if g == "family" else 0)
                        picked = defaultdict(int)
                        for _it in range(nitems):
                            k = int(rng.choice(len(ds), p=P))
                            d = ds[k]
                            if stock[d["id"]] <= 0:  # nhu cầu bị che
                                lost_today[d["id"]] += 1
                                o["lost"].append((rid, day, h, d["id"], 1))
                                if rng.random() < .35:
                                    continue
                                avail = np.array([stock[x["id"]] > 0 for x in ds], dtype=float)
                                if avail.sum() == 0:
                                    continue
                                Pm = P * avail
                                Pm /= Pm.sum()
                                d = ds[int(rng.choice(len(ds), p=Pm))]
                            picked[d["id"]] += 1
                        if not picked:
                            continue
                        minute = int(rng.integers(lo, max(hi, lo + 1)))
                        created = datetime(day.year, day.month, day.day, h, min(minute, 59), int(rng.integers(0, 60)))
                        oid += 1
                        items, subtotal = [], 0
                        by_id = {x["id"]: x for x in ds}
                        for did_, q in picked.items():
                            d = by_id[did_]
                            pr = self.dish_price(d, day, h)
                            stock[did_] -= q
                            sold_today[did_] += q
                            if stock[did_] <= 0 and did_ not in soldout_hour:
                                soldout_hour[did_] = h
                                o["dish_stock_ev"].append((rid, did_, created, 0, -q, "SOLD_OUT"))
                            itemid += 1
                            opts, optp = [], 0
                            if d["dtype"] in ("tra_sua", "tra_trai_cay", "sinh_to") and rng.random() < .6:
                                if rng.random() < .4:
                                    opts.append(("Size L", 7000))
                                    optp += 7000 * q
                                if rng.random() < .4:
                                    opts.append(("Thêm trân châu", 5000))
                                    optp += 5000 * q
                            items.append(dict(id=itemid, order_id=oid, dish_id=did_, price_at_purchase=pr, quantity=q, opts=opts, dish=d))
                            subtotal += pr * q + optp
                        dist = hav((r["lat"], r["lon"]), (cust["lat"], cust["lon"]))
                        fee = int(round((12000 + 4500 * dist) / 500) * 500)
                        disc, vcode = 0, None
                        for c in camps_today:
                            if subtotal >= c["min"]:
                                dd = min(c["cap"], int(subtotal * c["pct"] / 100 / 500) * 500)
                                if dd > disc:
                                    disc, vcode = dd, c["code"]
                        cx = max(i["dish"]["cx"] for i in items) + 1.2 * (len(items) - 1)
                        prep = float(rng.lognormal(math.log(max(cx, 2)), .25)) * (1 + .5 * overload) * sc["prep_mult"] * (1.15 if w["rain"] > .5 else 1)
                        accept = float(rng.uniform(.4, 3.0)) * (1 + overload)
                        dshort = .3 if heavy else (.12 if w["rain"] > .5 else 0.)
                        if r["key"] == "lau_f" and heavy:
                            dshort = .45  # S6
                        wait_drv = float(rng.exponential(3.0 * (1 + 2.2 * dshort) * (1 if 6 <= h <= 22 else 1.8)))
                        speed = float(rng.uniform(18, 25)) * (.75 if w["rain"] > .5 else 1)
                        travel = dist / speed * 60 * (1.35 if heavy else (1.15 if w["rain"] > .5 else 1))
                        status, reason, cancelled_by, rej_code = "DELIVERED", None, None, None
                        if overload > .35 and rng.random() < min(.5, .12 * overload):
                            status, rej_code, reason = "REJECTED", "OVERLOADED", "Quán đang quá tải, không nhận thêm đơn"
                        elif accept + wait_drv > 15 and rng.random() < (.08 + .5 * dshort):
                            status, cancelled_by, reason = "REJECTED", "CUSTOMER", "Khách hủy do chờ tài xế quá lâu"
                        drv = self.drivers[int(rng.integers(0, len(self.drivers)))]
                        t_acc = created + timedelta(minutes=accept)
                        t_asg = created + timedelta(minutes=accept + wait_drv)
                        t_ready = t_acc + timedelta(minutes=prep)
                        t_pick = max(t_ready, t_asg + timedelta(minutes=3)) + timedelta(minutes=1)
                        t_del = t_pick + timedelta(minutes=travel + 2)
                        row = dict(id=oid, _cust=cust, restaurant_id=rid, _drv=drv, order_status=status, delivery_latitude=round(cust["lat"], 6),
                                   delivery_longitude=round(cust["lon"], 6), special_instructions=None, subtotal=subtotal, delivery_fee=fee,
                                   discount_amount=disc, total_amount=subtotal + fee - disc, payment_method="COD" if rng.random() < .55 else "VNPAY",
                                   payment_status="PAID", cancellation_reason=reason, created_at=created, preparing_at=t_acc, accepted_at=t_acc,
                                   assigned_at=t_asg, ready_at=t_ready, picked_up_at=t_pick, delivered_at=t_del, rejected_at=None, cancelled_at=None,
                                   cancelled_by=cancelled_by, rejection_code=rej_code, _vcode=vcode, _dist=dist)
                        if status != "DELIVERED":
                            for i in items:  # trả lại tồn: đơn không thành
                                stock[i["dish_id"]] += i["quantity"]
                                sold_today[i["dish_id"]] -= i["quantity"]
                            row.update(delivered_at=None, ready_at=None, picked_up_at=None, assigned_at=None, preparing_at=None, accepted_at=None,
                                       _drv=None, payment_status="UNPAID")
                            if cancelled_by:
                                row["cancelled_at"] = created + timedelta(minutes=16)
                            else:
                                row["rejected_at"] = created + timedelta(minutes=2)
                        o["orders"].append(row)
                        o["items"].extend(items)
                        if status == "DELIVERED":
                            self._review(o, rng, row, items, r, cust, day, rating_hist, sc, t_del, accept, wait_drv, prep, travel)
                    n_today = len(o["orders"]) - n_before
                    o["browse"].append((rid, day, h, views + n_today * 3, n_today, 1))
                for d in ds:  # cuối ngày
                    sold_hist[rid][d["id"]].append(sold_today[d["id"]])
                    o["snap"].append((day, rid, d["id"], open_qty[d["id"]], sold_today[d["id"]], soldout_hour.get(d["id"]),
                                      max(stock[d["id"]], 0), lost_today[d["id"]]))
                self._inventory(o, rng, day, r, ds, sold_today, ing_state)
            day += timedelta(days=1)
        o["ing_state"] = ing_state
        o["rating_hist"] = rating_hist
        return o

    # ------------------------------------------------------------------ reviews
    def _review(self, o, rng, row, items, r, cust, day, rating_hist, sc, t_del, accept, wait_drv, prep, travel):
        late = max(0.0, accept + wait_drv + prep + travel - 35)
        probs = dict(ASPECT_BASE)
        for k2, v in CHRONIC.get(r["key"], {}).items():
            probs[k2] = probs.get(k2, 0) + v
        for asp, extra in sc["issue"].items():
            a2 = "TASTE" if asp == "TOO_SALTY" else asp
            probs[(a2, ISSUE_CODE[asp])] = probs.get((a2, ISSUE_CODE[asp]), 0) + extra
        if late > 12:
            probs[("DELIVERY", "LATE")] = probs.get(("DELIVERY", "LATE"), 0) + min(.6, late / 40)
        issues = [(asp, "negative", code) for (asp, code), p in probs.items() if rng.random() < p]
        score = r["quality"] + sc["quality"] + rng.normal(0, .55) - 1.15 * len(issues) - min(.8, late * .03) + (.2 if row["discount_amount"] > 0 else 0)
        rating = int(np.clip(round(score), 1, 5))
        p_write = (.10 + (.12 if rating <= 2 else 0) + (.05 if rating == 5 else 0)) * cust["rev"]
        if rng.random() > p_write:
            return
        aspects = list(issues)
        if rating >= 4 and rng.random() < .75:
            for a in rng.choice(["TASTE", "PORTION", "PRICE", "FRESHNESS", "DELIVERY", "PACKAGING"], size=int(rng.integers(1, 3)), replace=False):
                if not any(x[0] == a for x in aspects):
                    aspects.append((str(a), "positive", None))
        text, kind = texts.review_text(aspects, [i["dish"]["name"] for i in items], cust["group"], rng, rating)
        created = t_del + timedelta(minutes=float(rng.exponential(120)) + 10)
        rating_hist[r["id"]].append((day, rating))
        rv = dict(order_id=row["id"], restaurant_id=r["id"], rating=rating, comment=text, created_at=created, _cust=cust, aspects=aspects,
                  kind=kind, name=r["name"], reply=None, replied_at=None, reply_source=None)
        if text and ((rating <= 3 and rng.random() < .45) or (rating >= 4 and rng.random() < .25)):
            pool = texts.REPLY_NEG if rating <= 3 else texts.REPLY_POS
            rv["reply"] = str(rng.choice(pool[r["tone"]]))
            rv["replied_at"] = created + timedelta(hours=float(rng.uniform(1, 20)))
            rv["reply_source"] = "MANUAL"
        o["reviews"].append(rv)
        for a, pol, code in aspects:
            o["review_truth"].append((len(o["reviews"]) - 1, r["id"], a, pol, code))

    # ------------------------------------------------------------------ inventory (file 15)
    def _inventory(self, o, rng, day, r, ds, sold_today, ing_state):
        rid = r["id"]
        use_decl, use_true = defaultdict(float), defaultdict(float)
        for d in ds:
            q = sold_today[d["id"]]
            if q <= 0:
                continue
            for n, per in d["bom"].items():
                iid = self.ing[rid][n]["id"]
                use_decl[iid] += per * q
                use_true[iid] += self.true_bom[(d["id"], iid)] * q
        if r["key"] == "ga_a" and day >= date(2026, 11, 23):  # S9: thất thoát gà 8% ngoài định mức
            for n in ("Đùi gà", "Ức gà"):
                if n in self.ing[rid]:
                    use_true[self.ing[rid][n]["id"]] *= 1.08
        for n in self.ing[rid].values():
            st = ing_state[rid][n["id"]]
            iid = n["id"]
            arrive = [p for p in st["pend"] if p[0] <= day]
            st["pend"] = [p for p in st["pend"] if p[0] > day]
            for _, q in arrive:
                st["true"] += q
                st["sys"] += q
                note = "Nhập nước mắm NCC mới" if (r["key"] == "com_b" and day >= date(2026, 11, 8) and n["name"] == "Nước mắm") else "Nhập hàng"
                o["stock_tx"].append(dict(restaurant_id=rid, ingredient_id=iid, type="RECEIPT", qty=q, unit_cost=n["unit_cost"] * float(rng.uniform(.98, 1.04)),
                                          ts=self.utc(day, 7, int(rng.integers(0, 40))), note=note, created_by=None, source_order_id=None))
            cd, ct = use_decl[iid], use_true[iid]
            st["true"] -= ct
            st["sys"] -= cd
            st["hist"].append(ct)
            if cd > 0:
                o["stock_tx"].append(dict(restaurant_id=rid, ingredient_id=iid, type="CONSUMPTION", qty=round(cd, 4), unit_cost=n["unit_cost"],
                                          ts=self.utc(day, 22, 0), note="Tiêu hao theo định mức (gộp ngày)", created_by=None, source_order_id=None))
            avg = float(np.mean(st["hist"][-7:])) if st["hist"] else 0
            if avg > 0 and n["shelf"] <= 5 and st["true"] > avg * n["shelf"]:  # hủy phần vượt hạn dùng
                wq = st["true"] - avg * n["shelf"]
                st["true"] -= wq
                st["sys"] -= wq
                o["stock_tx"].append(dict(restaurant_id=rid, ingredient_id=iid, type="WASTE", qty=round(wq, 4), unit_cost=n["unit_cost"],
                                          ts=self.utc(day, 21, 30), note="Hủy hàng quá hạn", created_by=None, source_order_id=None))
            if day.weekday() == 6:  # kiểm kê Chủ nhật, đếm sai số ±3%
                cnt = max(0.0, st["true"] * float(rng.normal(1, .03)))
                st["sys"] = cnt
                o["stock_tx"].append(dict(restaurant_id=rid, ingredient_id=iid, type="STOCKTAKE", qty=round(cnt, 4), unit_cost=n["unit_cost"],
                                          ts=self.utc(day, 23, 0), note="Kiểm kê cuối tuần", created_by=None, source_order_id=None))
            par = (float(np.mean(st["hist"][-7:])) if st["hist"] else 0) * 2.5
            if st["true"] < par:
                qty = max(n["minq"], math.ceil((par * 1.2 - st["true"]) / n["pack"]) * n["pack"])
                st["pend"].append((day + timedelta(days=2), float(qty)))
