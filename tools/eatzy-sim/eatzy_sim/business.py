"""Phần nghiệp vụ ghép vào sau khi mô phỏng xong: phí giao, thanh toán, trạng thái đơn và tài xế thật cho từng đơn.

Không đổi số đơn, món, đánh giá, giảm giá hay các mốc thời gian mà Advisor đọc, và dùng bộ sinh số ngẫu nhiên riêng,
nên các con số trong báo cáo vẫn giữ nguyên."""
import math
from datetime import datetime, timedelta
from decimal import Decimal, InvalidOperation

import numpy as np

from . import config, world

# (giờ bắt đầu, giờ kết thúc) theo giờ địa phương; >24 là qua nửa đêm
SHIFTS = [(6, 15), (10, 14.5), (10, 21), (16, 25.5), (10, 21), (17, 23)]
ASSIGN_LIMIT = timedelta(minutes=29)  # order-service tự hủy đơn sau 30 phút không có tài xế


class Rules:
    """Giá trị nghiệp vụ đọc từ bảng system_configuration; thiếu thì báo lỗi, không tự thay bằng số khác."""
    KEYS = ("RESTAURANT_COMMISSION_RATE", "DRIVER_COMMISSION_RATE", "DELIVERY_BASE_FEE", "DELIVERY_BASE_DISTANCE", "DELIVERY_PER_KM_FEE", "DELIVERY_MIN_FEE")

    def __init__(self, cfg):
        try:
            v = [Decimal(str(cfg[k]).strip()) for k in self.KEYS]
        except (KeyError, InvalidOperation) as e:
            raise RuntimeError(f"system_configuration thiếu hoặc sai: {e}")
        self.restaurant_pct, self.driver_pct = v[:2]
        self.base, self.base_km, self.per_km, self.min_fee = map(float, v[2:])

    def delivery_fee(self, km, w, hour):
        """DefaultDeliveryFeeCalculator x DynamicPricingService (phần cung/cầu coi như cân bằng = 1.0)."""
        code = w["code"] or 0  # mã WMO của Open-Meteo -> hệ số như WeatherService
        weather = 1.5 if code >= 95 else 1.2 if code in (61, 63, 65, 80, 81, 82) else 1.1 if 45 <= code <= 57 else 1.0
        surge = min(2.5, weather * (1.2 if hour in (11, 12, 18, 19) else 1.0))
        return int(math.floor(max(self.min_fee, (self.base + max(0.0, km - self.base_km) * self.per_km) * surge) + .5))


def km(a, b):
    x = math.radians(b[1] - a[1]) * math.cos(math.radians((a[0] + b[0]) / 2))
    return 6371 * math.hypot(x, math.radians(b[0] - a[0]))


def complete(sim, orders, wx, rules):
    rng = np.random.default_rng(config.SEED + 7)
    mins = lambda lo, hi: timedelta(minutes=float(rng.uniform(lo, hi)))
    habit = {c["idx"]: rng.dirichlet(np.array(config.PAYMENT_MIX) * 4) for c in sim.customers}  # thói quen thanh toán riêng của từng khách
    shops = {r["id"]: r for r in sim.R}
    for row in sorted(orders, key=lambda r: (r["created_at"], r["id"])):
        t0, done = row["created_at"], row["order_status"] == "DELIVERED"
        road = max(.1, round(row["_dist"] * 1.3, 2))  # đường đi thực tế dài hơn đường chim bay
        fee = rules.delivery_fee(road, wx.get((t0.date(), t0.hour), dict(code=0)), t0.hour)
        method = str(rng.choice(["COD", "WALLET", "VNPAY"], p=habit[row["_cust"]["idx"]]))
        if not done and row["cancelled_by"] == "CUSTOMER":  # quán đã nhận, khách bỏ vì chờ tài xế
            row["accepted_at"] = row["preparing_at"] = t0 + mins(.5, 3)
        seen = row["accepted_at"] or row["rejected_at"]
        # quán chỉ thấy đơn VNPAY sau khi khách trả tiền
        paid = None if method == "COD" else t0 if method == "WALLET" else t0 + (seen - t0) * float(rng.uniform(.3, .8))
        row.update(_r=shops[row["restaurant_id"]], _paid_at=paid, _closed_at=row["delivered_at"] or row["cancelled_at"] or row["rejected_at"],
                   payment_method=method, delivery_fee=fee, total_amount=row["subtotal"] + fee - row["discount_amount"], distance_snapshot=road,
                   workflow_status="COMPLETED" if done else "CANCELLED", payment_status="PAID" if done else "REFUNDED" if paid else "CANCELLED")
        if done:
            row["assigned_at"] = min(row["assigned_at"], row["accepted_at"] + ASSIGN_LIMIT)
        elif not row["cancelled_by"]:
            row["cancelled_by"] = "RESTAURANT"
    assign_drivers(sim, [r for r in orders if r["order_status"] == "DELIVERED"], shops)


def assign_drivers(sim, delivered, shops):
    """Mỗi đơn cho một tài xế đang rảnh, ưu tiên đúng ca, gần quán và ít chuyến; không ai giao hai đơn cùng lúc."""
    clusters = list(world.CLUSTERS.values())
    for d in sim.drivers:
        home = clusters[d["idx"] % len(clusters)]
        d.update(home=home, pos=home, busy=datetime(2000, 1, 1), shift=SHIFTS[d["idx"] % len(SHIFTS)], off=d["idx"] * 3 % 7, day=None, trips=0)
    for row in sorted(delivered, key=lambda r: (r["assigned_at"], r["id"])):
        t = row["assigned_at"]
        shop = (shops[row["restaurant_id"]]["lat"], shops[row["restaurant_id"]]["lon"])
        hour, dow, best = t.hour + t.minute / 60, t.weekday(), None
        for d in sim.drivers:
            if d["busy"] > t:
                continue
            if d["day"] != t.date():
                d.update(day=t.date(), trips=0, pos=d["home"])
            a, b = d["shift"]
            on = (a <= hour < b and d["off"] != dow) or (hour + 24 < b and d["off"] != (dow - 1) % 7)
            dist = km(d["pos"], shop)
            key = (not on, dist > 5, round(dist), d["trips"], d["idx"])
            if best is None or key < best[0]:
                best = (key, d)
        if best is None:
            raise RuntimeError(f"Không còn tài xế rảnh cho đơn {row['id']} lúc {t}; tăng SIM_DRIVERS")
        d = best[1]
        d.update(busy=row["delivered_at"], pos=(row["_cust"]["lat"], row["_cust"]["lon"]), trips=d["trips"] + 1)
        row["_drv"] = d
