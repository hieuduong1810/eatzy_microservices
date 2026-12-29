"""Đọc dữ liệu nguồn của một quán và dựng bảng nhu cầu theo ngày (đã hiệu chỉnh phần bị che do hết hàng)."""
from datetime import date, datetime, timedelta, timezone

import numpy as np
import pandas as pd

from . import config, db

LOCAL = "date(date_add(o.created_at, interval 7 hour))"
# order-service lưu price_at_purchase = (giá món + tuỳ chọn) x số lượng; ở đây cần giá của một phần, không gồm tuỳ chọn.
UNIT_PRICE = """coalesce(oi.unit_price_snapshot, oi.price_at_purchase / nullif(oi.quantity, 0)
                 - coalesce((select sum(x.price_at_purchase) from eatzy_order_db.order_item_options x where x.order_item_id=oi.id), 0))"""


def today() -> date:
    if config.TODAY:
        return date.fromisoformat(config.TODAY)
    return (datetime.now(timezone.utc) + timedelta(hours=config.TZ_OFFSET)).date()  # container chạy giờ UTC


def dishes(rid: int) -> pd.DataFrame:
    return db.q("""select id as dish_id, name, price, cost_price, perishability, salvage_rate, dish_type, availability_quantity, category_id
                   from eatzy_restaurant_db.dishes where restaurant_id=:r and coalesce(active,1)=1""", r=rid)


def daily_sales(rid: int) -> pd.DataFrame:
    df = db.q(f"""select {LOCAL} as day, oi.dish_id, sum(oi.quantity) as qty, avg({UNIT_PRICE}) as price, count(distinct o.id) as orders
                  from eatzy_order_db.orders o join eatzy_order_db.order_items oi on oi.order_id=o.id
                  where o.restaurant_id=:r and o.order_status='DELIVERED' group by 1, 2""", r=rid)
    df["day"] = pd.to_datetime(df["day"]).dt.date
    return df


def order_headers(rid: int, since: date | None = None) -> pd.DataFrame:
    sql = f"""select o.id as order_id, {LOCAL} as day, hour(date_add(o.created_at, interval 7 hour)) as hour, o.order_status, o.subtotal, o.discount_amount,
                     o.delivery_fee, timestampdiff(minute, o.created_at, o.delivered_at) as total_min, timestampdiff(minute, o.created_at, o.assigned_at) as wait_min,
                     timestampdiff(minute, o.accepted_at, o.ready_at) as prep_min, o.rejection_code, o.cancelled_by
              from eatzy_order_db.orders o where o.restaurant_id=:r"""
    df = db.q(sql, r=rid)
    df["day"] = pd.to_datetime(df["day"]).dt.date
    return df[df["day"] >= since] if since else df


def order_items(rid: int, since: date | None = None) -> pd.DataFrame:
    df = db.q(f"""select o.id as order_id, {LOCAL} as day, oi.dish_id, oi.quantity, {UNIT_PRICE} as price_at_purchase
                  from eatzy_order_db.orders o join eatzy_order_db.order_items oi on oi.order_id=o.id
                  where o.restaurant_id=:r and o.order_status='DELIVERED'""", r=rid)
    df["day"] = pd.to_datetime(df["day"]).dt.date
    return df[df["day"] >= since] if since else df


def snapshots(rid: int) -> pd.DataFrame:
    """Giờ hết món theo ngày: ảnh chụp của bộ mô phỏng, và giờ restaurant-service ghi khi món thật sự về 0 (không trùng ngày + món)."""
    df = db.q("""select day, dish_id, open_qty, sold_qty, soldout_hour, close_qty from eatzy_ai_db.dish_stock_snapshot where restaurant_id=:r
                 union all
                 select r.day, r.dish_id, null, null, r.sold_out_hour, 0 from eatzy_restaurant_db.dish_sold_out r
                 where r.restaurant_id=:r and not exists (select 1 from eatzy_ai_db.dish_stock_snapshot s where s.day=r.day and s.dish_id=r.dish_id)""", r=rid)
    df["day"] = pd.to_datetime(df["day"]).dt.date
    return df


def browse(rid: int) -> pd.DataFrame:
    """Lượt xem theo giờ: của bộ mô phỏng, và lượt khách mở trang quán do restaurant-service đếm. Số đơn của giờ mở lấy từ bảng đơn."""
    df = db.q("""select day, hour, views, orders, is_open from eatzy_ai_db.browse_hourly where restaurant_id=:r
                 union all
                 select v.day, v.hour, v.views, if(v.is_open=1, coalesce(o.n, 0), 0), v.is_open
                 from eatzy_restaurant_db.store_view_hourly v
                 left join (select date(date_add(created_at, interval 7 hour)) as day, hour(date_add(created_at, interval 7 hour)) as hour, count(*) as n
                            from eatzy_order_db.orders where restaurant_id=:r group by 1, 2) o on o.day=v.day and o.hour=v.hour
                 where v.restaurant_id=:r and not exists (select 1 from eatzy_ai_db.browse_hourly b where b.restaurant_id=v.restaurant_id and b.day=v.day and b.hour=v.hour)""", r=rid)
    df["day"] = pd.to_datetime(df["day"]).dt.date
    return df


def campaigns(rid: int) -> pd.DataFrame:
    df = db.q("""select v.id, v.code, v.discount_value, v.min_order_value, date(date_add(v.start_date, interval 7 hour)) as start_day,
                        date(date_add(v.end_date, interval 7 hour)) as end_day
                 from eatzy_payment_db.vouchers v join eatzy_payment_db.voucher_restaurant vr on vr.voucher_id=v.id where vr.restaurant_id=:r""", r=rid)
    for c in ("start_day", "end_day"):
        df[c] = pd.to_datetime(df[c]).dt.date
    return df


def hour_profile(headers: pd.DataFrame) -> np.ndarray:
    h = headers[headers["order_status"] == "DELIVERED"].groupby("hour").size().reindex(range(24), fill_value=0).astype(float)
    return (h / max(h.sum(), 1)).values


def demand_table(rid: int, compensate: bool = True) -> pd.DataFrame:
    """Nhu cầu ước lượng theo (ngày, món), có cộng bù phần bị che khi hết hàng (dựa trên giờ hết và đường cong giờ của quán)."""
    sales, snaps, hdr = daily_sales(rid), snapshots(rid), order_headers(rid)
    # chỉ tính những ngày đã kết thúc: đơn của hôm nay mới là một phần ngày, tính vào sẽ làm lệch dự báo
    prof = hour_profile(hdr[hdr["day"] < today()])
    ds = dishes(rid)
    days = sorted(d for d in set(sales["day"]) | set(snaps["day"]) if d < today())
    if not days:
        return pd.DataFrame()
    full = pd.MultiIndex.from_product([days, ds["dish_id"]], names=["day", "dish_id"]).to_frame(index=False)
    t = full.merge(sales[["day", "dish_id", "qty", "price"]], on=["day", "dish_id"], how="left").merge(snaps, on=["day", "dish_id"], how="left")
    t["qty"] = t["qty"].fillna(0)
    cum = np.cumsum(prof)

    def frac(h):
        if pd.isna(h):
            return 1.0
        h = int(h)
        return float(np.clip(cum[h] - 0.5 * prof[h], 0.15, 1.0))
    t["frac"] = t["soldout_hour"].apply(frac)
    t["censored"] = t["soldout_hour"].notna().astype(int)
    t["demand"] = np.where(t["censored"] == 1, np.minimum(t["qty"] / t["frac"], t["qty"] * 3.0), t["qty"]) if compensate else t["qty"]
    return t.merge(ds[["dish_id", "name", "price", "cost_price", "perishability", "salvage_rate", "dish_type"]].rename(columns={"price": "price_now"}), on="dish_id")
