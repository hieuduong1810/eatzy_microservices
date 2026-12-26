"""Sổ cái ví, theo đúng PaymentParticipantService: mỗi bút toán cập nhật số dư và ghi balance_after."""
import heapq
from collections import defaultdict
from datetime import datetime, timedelta
from decimal import ROUND_HALF_UP, Decimal

from . import config

ZERO, CENT = Decimal(0), Decimal("0.01")
TREASURY_OPENING = Decimal(50_000_000)


def dec(x):
    return Decimal(str(x)).quantize(CENT, ROUND_HALF_UP)


def split(row, rules):
    """Tiền quán và tài xế nhận; phần còn lại (trừ voucher) là của sàn."""
    pct = lambda amount, rate: (dec(amount) * rate / 100).quantize(CENT, ROUND_HALF_UP)
    return dec(row["subtotal"]) - pct(row["subtotal"], rules.restaurant_pct), dec(row["delivery_fee"]) - pct(row["delivery_fee"], rules.driver_pct)


class Ledger:
    def __init__(self):
        self.balance, self.last, self.rows = defaultdict(lambda: ZERO), {}, []

    def post(self, user, ts, amount, typ, order=None, text=None):
        if amount == 0:
            return
        self.balance[user] += amount
        if self.balance[user] < 0:
            raise RuntimeError(f"Ví của user {user} bị âm ở đơn {order} ({typ})")
        self.last[user] = ts
        self.rows.append(dict(user=user, amount=amount, balance_after=self.balance[user], transaction_type=typ, order_id=order, ts=ts,
                              description=text or f"{typ} for order #{order}"))


def build(orders, owners, demo, rng, start, end, rules):
    """Phát lại toàn bộ dòng tiền theo thời gian. Trả về (ledger, payments)."""
    led, adm = Ledger(), config.TREASURY_ID
    q, n, pays = [], 0, {}

    def at(ts, kind, x):
        nonlocal n
        n += 1
        heapq.heappush(q, (ts, n, kind, x))

    first = datetime(start.year, start.month, start.day)
    led.post(adm, first, TREASURY_OPENING, "DEPOSIT", text="Vốn hoạt động ban đầu của sàn")
    for row in orders:
        row["_rest_net"], row["_drv_net"] = split(row, rules)
        p = pays[row["id"]] = dict(order_id=row["id"], amount=dec(row["total_amount"]), customer_id=row["_cust"]["uid"], method=row["payment_method"], driver_id=None,
                                   cancelled=row["order_status"] != "DELIVERED", settled=False, status="UNPAID", created_at=row["created_at"], expires_at=None,
                                   provider_reference=None, provider_transaction=None, version=1)
        if p["method"] == "VNPAY":
            p.update(status="WAITING_PAYMENT", provider_reference=f"SIM{row['id']:09d}", expires_at=row["created_at"] + timedelta(minutes=15))
        if row["_paid_at"]:
            # trả bằng ví: nếu thiếu tiền, khách nạp trước khi bấm đặt
            at(row["_paid_at"] - (timedelta(minutes=3) if p["method"] == "WALLET" else timedelta(0)), "topup" if p["method"] == "WALLET" else "vnpay", row)
        if row["order_status"] == "DELIVERED":
            if p["method"] == "COD":
                at(row["assigned_at"] - timedelta(seconds=40), "cod_topup", row)
            at(row["delivered_at"], "settle", row)
        else:
            at(row["_closed_at"], "cancel", row)
    day = start
    while day <= end:
        if day.weekday() == 0:
            for k, owner in enumerate(owners.values()):
                at(datetime(day.year, day.month, day.day, 9, 0) + timedelta(minutes=3 * k + int(rng.integers(0, 3))), "withdraw_shop", owner)
        if day.weekday() == 2:
            at(datetime(day.year, day.month, day.day, 5, 0), "withdraw_drivers", None)
        day += timedelta(days=1)

    for x in demo:
        at(datetime(end.year, end.month, end.day, 23, 59, 50), "demo", x)

    drivers = set()
    # Tiền ví đã hứa cho các đơn vừa nạp nhưng chưa trừ, để hai đơn sát nhau không dùng chung một khoản
    hold = defaultdict(lambda: ZERO)

    def topup(user, need, ts, choices, text):
        if led.balance[user] - hold[user] < need:
            amount = Decimal(int(rng.choice(choices)))
            short = need - (led.balance[user] - hold[user])
            if amount < short:
                amount = (short / 50_000).to_integral_value(rounding="ROUND_CEILING") * 50_000
            led.post(user, ts, amount, "DEPOSIT", text=text)
        hold[user] += need

    while q:
        ts, _, kind, x = heapq.heappop(q)
        if kind == "demo":
            if led.balance[x] < 2_000_000:
                led.post(x, ts, Decimal(2_000_000), "DEPOSIT", text="Nạp tiền vào ví Eatzy")
            continue
        if kind == "withdraw_shop":
            amount = (led.balance[x] * Decimal("0.9") / 10_000).to_integral_value(rounding="ROUND_FLOOR") * 10_000
            led.post(x, ts, -amount, "WITHDRAWAL", text="Rút doanh thu tuần về tài khoản ngân hàng")
            continue
        if kind == "withdraw_drivers":
            for k, u in enumerate(sorted(drivers)):
                at(ts + timedelta(seconds=20 * k), "withdraw_driver", u)
            continue
        if kind == "withdraw_driver":
            spare = led.balance[x] - hold[x] - 500_000
            if spare >= 300_000:
                led.post(x, ts, -((spare / 50_000).to_integral_value(rounding="ROUND_FLOOR") * 50_000), "WITHDRAWAL", text="Rút thu nhập về tài khoản ngân hàng")
            continue
        oid, p, total = x["id"], pays[x["id"]], dec(x["total_amount"])
        cust = x["_cust"]["uid"]
        if kind == "topup":
            topup(cust, total, ts, [100_000, 200_000, 200_000, 300_000, 500_000], "Nạp tiền vào ví Eatzy")
            at(x["_paid_at"], "wallet", x)
        elif kind == "wallet":
            hold[cust] -= total
            led.post(cust, ts, -total, "PAYMENT", oid)
            led.post(adm, ts, total, "PAYMENT_RECEIVED", oid)
            p.update(status="PAID")
        elif kind == "vnpay":
            led.post(adm, ts, total, "PAYMENT_RECEIVED", oid)
            p.update(status="PAID", provider_transaction=f"SIMTX{oid:09d}")
        elif kind == "cod_topup":
            u = x["_drv"]["uid"]
            drivers.add(u)
            topup(u, total, ts, [500_000, 500_000, 1_000_000], "Tài xế nạp tiền mặt COD vào ví")
            at(x["assigned_at"], "cod", x)
        elif kind == "cod":
            u = x["_drv"]["uid"]
            hold[u] -= total
            led.post(u, ts, -total, "PAYMENT", oid)
            led.post(adm, ts, total, "COD_RECEIVED", oid)
            p.update(status="COD_COLLECTED", driver_id=u)
        elif kind == "settle":
            u = x["_drv"]["uid"]
            drivers.add(u)
            led.post(adm, ts, -(x["_rest_net"] + x["_drv_net"]), "COMMISSION_PAID", oid)
            led.post(u, ts, x["_drv_net"], "DELIVERY_EARNING", oid)
            led.post(owners[x["restaurant_id"]], ts, x["_rest_net"], "RESTAURANT_EARNING", oid)
            p.update(status="SETTLED", settled=True, version=3)
        elif kind == "cancel":
            if p["status"] == "PAID":
                led.post(adm, ts, -total, "REFUND", oid)
                led.post(cust, ts, total, "REFUND", oid)
                p.update(status="REFUNDED", version=2)
            else:
                p.update(status="CANCELLED", version=2)
    return led, pays
