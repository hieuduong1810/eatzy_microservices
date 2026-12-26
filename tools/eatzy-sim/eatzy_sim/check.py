"""Kiểm tra dữ liệu demo: chỉ đọc. Mỗi truy vấn đếm số dòng SAI, phải bằng 0."""
from . import config, db

W = "eatzy_payment_db.wallet_transactions t join eatzy_payment_db.wallets w on w.id=t.wallet_id"
O = "eatzy_order_db.orders"
NET = """(select t.order_id, sum(if(w.user_id=o.customer_id,t.amount,0)) cust, sum(if(w.user_id=o.driver_id,t.amount,0)) drv,
          sum(if(w.user_id=o.restaurant_owner_id,t.amount,0)) rest, sum(if(w.user_id={adm},t.amount,0)) adm
          from {W} join {O} o on o.id=t.order_id group by t.order_id)""".format(W=W, O=O, adm=config.TREASURY_ID)
CHECKS = {
    # 1. số dư = tổng giao dịch; balance_after khớp từng dòng
    "wallet balance differs from its transactions": "select count(*) from eatzy_payment_db.wallets w left join (select wallet_id, sum(amount) s from eatzy_payment_db.wallet_transactions group by wallet_id) l on l.wallet_id=w.id where w.balance<>coalesce(l.s,0)",
    "running balance is wrong on a transaction": "select count(*) from (select balance_after, sum(amount) over (partition by wallet_id order by created_at, id) s from eatzy_payment_db.wallet_transactions) x where s<>balance_after",
    # 2. không ví nào âm, tại bất kỳ thời điểm nào
    "wallet below zero at some moment": "select (select count(*) from eatzy_payment_db.wallets where balance<0)+(select count(*) from eatzy_payment_db.wallet_transactions where balance_after<0)",
    # 3. tài xế không giao hai đơn cùng lúc (app xóa assigned_at khi tài xế nhận đơn, nên bỏ qua đơn đặt thật)
    "driver on two orders at once": f"select count(*) from (select assigned_at, lag(delivered_at) over (partition by driver_id order by assigned_at) prev from {O} where order_status='DELIVERED' and assigned_at is not null) x where prev>assigned_at",
    # 4. mỗi đơn giao xong được quyết toán đúng một lần
    "delivered order not settled exactly once": f"select count(*) from {O} o left join (select order_id, sum(transaction_type='COMMISSION_PAID') a, sum(transaction_type='DELIVERY_EARNING') b, sum(transaction_type='RESTAURANT_EARNING') c from eatzy_payment_db.wallet_transactions group by order_id) t on t.order_id=o.id left join eatzy_payment_db.order_payments p on p.order_id=o.id where o.order_status='DELIVERED' and (coalesce(a,0)<>1 or coalesce(b,0)<>1 or coalesce(c,0)<>1 or not coalesce(p.settled,0) or p.status<>'SETTLED')",
    "cancelled order was settled": f"select count(*) from {O} o left join eatzy_payment_db.order_payments p on p.order_id=o.id where o.order_status<>'DELIVERED' and (p.order_id is null or p.settled or not p.cancelled)",
    "delivered order has no driver": f"select count(*) from {O} where order_status='DELIVERED' and driver_id is null",
    "payment record differs from its order": f"select count(*) from {O} o left join eatzy_payment_db.order_payments p on p.order_id=o.id where p.order_id is null or p.method<>o.payment_method or p.amount<>o.total_amount",
    # 5. tiền từng đơn đúng cho từng bên
    "money in one order is wrong for someone": f"""select count(*) from {O} o left join {NET} n on n.order_id=o.id where
        coalesce(n.rest,0)<>if(o.order_status='DELIVERED',o.restaurant_earning_snapshot,0)
        or coalesce(n.drv,0)<>if(o.order_status='DELIVERED',o.driver_earning_snapshot-if(o.payment_method='COD',o.total_amount,0),0)
        or coalesce(n.cust,0)<>if(o.payment_method='WALLET' and o.order_status='DELIVERED',-o.total_amount,if(o.payment_method='VNPAY' and o.payment_status='REFUNDED',o.total_amount,0))
        or coalesce(n.adm,0)<>if(o.order_status='DELIVERED',o.total_amount-o.restaurant_earning_snapshot-o.driver_earning_snapshot,0)""",
    "commission differs from system_configuration": f"""select count(*) from {O} o where
        o.restaurant_earning_snapshot<>o.subtotal-round(o.subtotal*(select config_value+0 from eatzy_system_config_db.system_configuration where config_key='RESTAURANT_COMMISSION_RATE')/100,2)
        or o.driver_earning_snapshot<>o.delivery_fee-round(o.delivery_fee*(select config_value+0 from eatzy_system_config_db.system_configuration where config_key='DRIVER_COMMISSION_RATE')/100,2)""",
    "order total differs from its items": f"select count(*) from {O} o join (select order_id, sum(price_at_purchase) s from eatzy_order_db.order_items group by order_id) i on i.order_id=o.id where i.s<>o.subtotal or o.total_amount<>o.subtotal+o.delivery_fee-o.discount_amount",
    "times out of order": f"select count(*) from {O} where order_status='DELIVERED' and not (created_at<accepted_at and accepted_at<=assigned_at and accepted_at<ready_at and ready_at<picked_up_at and assigned_at<picked_up_at and picked_up_at<delivered_at)",
    "earnings summary missing or wrong": f"select count(*) from {O} o left join eatzy_order_db.order_earnings_summary e on e.order_id=o.id where o.order_status='DELIVERED' and (e.id is null or e.driver_net_earning+e.restaurant_net_earning+e.platform_total_earning<>o.total_amount)",
    "voucher used too often or miscounted": "select (select count(*) from (select 1 from eatzy_payment_db.voucher_reservations r join eatzy_payment_db.vouchers v on v.id=r.voucher_id where r.active group by r.voucher_id, r.customer_id having count(*)>max(v.usage_limit_per_user)) x)+(select count(*) from eatzy_payment_db.vouchers v where v.total_quantity-v.remaining_quantity<>(select count(*) from eatzy_payment_db.voucher_reservations r where r.voucher_id=v.id and r.active))",
    "driver trip count is wrong": "select count(*) from eatzy_auth_db.driver_profiles p left join (select driver_user_id, count(*) n from eatzy_auth_db.driver_completed_trips group by driver_user_id) t on t.driver_user_id=p.user_id where coalesce(p.completed_trips,0)<>coalesce(t.n,0)",
    "sold stock differs from delivered items": f"""select count(*) from eatzy_ai_db.dish_stock_snapshot s left join (
        select oi.dish_id, date(date_add(o.created_at, interval 7 hour)) d, sum(oi.quantity) q from {O} o join eatzy_order_db.order_items oi on oi.order_id=o.id
        where o.order_status='DELIVERED' group by 1, 2) i on i.dish_id=s.dish_id and i.d=s.day where coalesce(i.q,0)<>s.sold_qty""",
}


def main(conn):
    bad = 0
    for name, sql in CHECKS.items():
        n = int(db.run(conn, sql)[0][0] or 0)
        bad += n > 0
        print(f"{'OK  ' if n == 0 else 'FAIL'} {name}: {n}")
    print("\nOrders by result:")
    for r in db.run(conn, f"select concat(order_status, coalesce(concat(' by ', cancelled_by), '')), coalesce(cancellation_reason,''), count(*), round(100*count(*)/sum(count(*)) over (),2) from {O} group by 1,2 order by 3 desc"):
        print(f"  {r[0]:<24}{r[2]:>7}  {r[3]:>6}%  {r[1]}")
    print("Payment methods:", ", ".join(f"{a} {b}%" for a, b in db.run(conn, f"select payment_method, round(100*count(*)/sum(count(*)) over (),1) from {O} group by 1")))
    print("Wallet movements:")
    for r in db.run(conn, "select transaction_type, count(*), sum(amount) from eatzy_payment_db.wallet_transactions group by 1 order by 2 desc"):
        print(f"  {r[0]:<20}{r[1]:>8}{r[2]:>20,.0f}đ")
    if bad:
        raise SystemExit(f"{bad} check(s) failed")
    print("All checks passed")
