"""Ghi thế giới mô phỏng vào các CSDL của Eatzy (tên cột đọc từ information_schema)."""
import hashlib, re, unicodedata, uuid
from datetime import date, datetime, timedelta

import bcrypt
import numpy as np

from . import business, config, db, money, scenarios, world

AUTH, REST, ORD, INT, PAY, SIM, AI, CONF, CART, CHAT = (
    "eatzy_auth_db", "eatzy_restaurant_db", "eatzy_order_db", "eatzy_interaction_db", "eatzy_payment_db", "eatzy_sim_db", "eatzy_ai_db",
    "eatzy_system_config_db", "eatzy_cart_db", "eatzy_communication_db")
MARKER = "eatzy_demo_marker"  # CSDL rỗng đánh dấu máy chủ demo; CSDL thật không bao giờ có
KEEP = {"flyway_schema_history", "roles", "permissions", "permission_role"}

# Chỉ thêm khóa còn thiếu, không ghi đè giá trị đang có: thiếu các khóa này thì ứng dụng từ chối đặt đơn.
SYSTEM_CONFIG = [("DELIVERY_BASE_FEE", "15000", "Phí giao cơ bản (VND)"), ("DELIVERY_BASE_DISTANCE", "3", "Quãng đường tính phí cơ bản (km)"),
                 ("DELIVERY_PER_KM_FEE", "5000", "Phí mỗi km tiếp theo (VND)"), ("DELIVERY_MIN_FEE", "10000", "Phí giao tối thiểu (VND)"),
                 ("DRIVER_SEARCH_RADIUS_KM", "5", "Bán kính tìm tài xế (km)"),
                 # payment-service, giao diện tài xế và trang quản trị cùng đọc hai khóa _RATE này
                 ("RESTAURANT_COMMISSION_RATE", "15", "Hoa hồng thu của quán (%)"), ("DRIVER_COMMISSION_RATE", "20", "Hoa hồng thu trên phí giao của tài xế (%)")]


def slug(s):
    s = unicodedata.normalize("NFD", s.replace("đ", "d").replace("Đ", "D"))
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", "-", s.lower()).strip("-")


def u(dt):
    """Giờ địa phương mô phỏng -> UTC để lưu (Hibernate lưu Instant theo UTC)."""
    return None if dt is None else dt - timedelta(hours=config.TZ_OFFSET_H)


def require_demo(conn):
    """Chặn việc xóa nhầm CSDL thật: chỉ chạy trên máy chủ đã được đánh dấu là CSDL demo."""
    if not db.run(conn, "select 1 from information_schema.schemata where schema_name=%s", (MARKER,)):
        raise SystemExit(f"DỪNG: {config.DB['host']}:{config.DB['port']} chưa được đánh dấu là CSDL demo. Không xóa gì cả.\n"
                         f"Nếu chắc chắn toàn bộ dữ liệu Eatzy ở đó được phép xóa, hãy tự chạy: CREATE DATABASE {MARKER};")


def rules(conn):
    return business.Rules(dict(db.run(conn, f"select config_key, config_value from {CONF}.system_configuration")))


def reset(conn):
    require_demo(conn)
    for schema in (AUTH, REST, ORD, INT, PAY, CART, CHAT):  # giữ vai trò, quyền và system_configuration
        names = [r[0] for r in db.run(conn, "select table_name from information_schema.tables where table_schema=%s and table_type='BASE TABLE'", (schema,))]
        db.truncate(conn, schema, [n for n in names if n not in KEEP])
    with conn.cursor() as c:
        c.execute(f"drop database if exists {SIM}")
        c.execute(f"create database {SIM} character set utf8mb4")
        c.execute(f"create database if not exists {AI} character set utf8mb4")
        for t in ("browse_hourly", "dish_stock_snapshot", "dish_stock_event", "event", "advisor_report", "action_audit", "model_metric"):
            c.execute(f"drop table if exists {AI}.{t}")
    conn.commit()
    db._cols_cache.clear()


def ddl_aux(conn):
    stm = [
        f"create table {SIM}.sim_scenario (code varchar(8), restaurant_key varchar(32), restaurant_id bigint, from_date date, to_date date, description text, trace text)",
        f"create table {SIM}.sim_lost_demand (day date, restaurant_id bigint, dish_id bigint, lost_qty int)",
        f"create table {SIM}.sim_price_history (dish_id bigint, from_date date, price decimal(10,2))",
        f"create table {SIM}.sim_true_bom (dish_id bigint, ingredient_id bigint, true_qty decimal(14,4))",
        f"create table {SIM}.sim_elasticity (dish_id bigint, epsilon decimal(5,2), dish_type varchar(40))",
        f"create table {SIM}.sim_review_truth (review_id bigint, restaurant_id bigint, aspect varchar(24), polarity varchar(12), issue_code varchar(24))",
        f"create table {SIM}.sim_restaurant (restaurant_id bigint, restaurant_key varchar(32), type varchar(16), role varchar(16), tone varchar(16), base_orders_per_day decimal(8,2))",
        f"create table {AI}.browse_hourly (restaurant_id bigint, day date, hour tinyint, views int, orders int, is_open tinyint, primary key(restaurant_id, day, hour))",
        f"create table {AI}.dish_stock_snapshot (day date, restaurant_id bigint, dish_id bigint, open_qty int, sold_qty int, soldout_hour tinyint null, close_qty int, primary key(day, dish_id))",
        f"create table {AI}.event (id bigint primary key, type varchar(16), name varchar(120), start_at datetime, end_at datetime, importance tinyint, scope varchar(40), source varchar(24), external_id varchar(40))",
        f"create table {AI}.dish_stock_event (restaurant_id bigint, dish_id bigint, ts datetime, available_qty int, delta int, reason varchar(24))",
    ]
    with conn.cursor() as c:
        for s in stm:
            c.execute(s)
    conn.commit()


def driver_documents(d):
    """Hồ sơ đủ mục để tài xế bật nhận đơn được (DriverKycEligibility). Mọi số giấy tờ đều là số giả theo thứ tự tài xế."""
    n, lat, lon = d["idx"] + 1, *list(world.CLUSTERS.values())[d["idx"] % len(world.CLUSTERS)]
    img = "https://placehold.co/600x400?text="
    return dict(national_id_number=f"000000{n:06d}", national_id_front=img + "CCCD+mat+truoc", national_id_back=img + "CCCD+mat+sau", profile_photo=img + "Tai+xe",
                driver_license_number=f"DEMO{n:06d}", driver_license_class="A1", driver_license_image=img + "Bang+lai", driver_license_expiry=date(2030, 12, 31),
                bank_name="Ngân hàng Demo", bank_branch="TP. Thủ Đức", bank_account_holder=d["name"], bank_account_number=f"0000{n:06d}", tax_code=f"0000{n:06d}",
                vehicle_year=2022, vehicle_registration_image=img + "Dang+ky+xe", vehicle_insurance_image=img + "Bao+hiem+xe", vehicle_insurance_expiry=date(2028, 12, 31),
                vehicle_photo=img + "Xe+may", criminal_record_number=f"LLTP{n:06d}", criminal_record_image=img + "Ly+lich+tu+phap", criminal_record_issue_date=date(2026, 6, 1),
                current_latitude=round(lat, 6), current_longitude=round(lon, 6))


def seed_world(conn, sim, end):
    """users/restaurants/dishes/kho/giờ mở cửa/voucher. Trả về map id."""
    rng = np.random.default_rng(config.SEED + 1)
    pw = bcrypt.hashpw(config.DEMO_PASSWORD.encode(), bcrypt.gensalt(10)).decode()
    now = datetime(2026, 8, 25)
    names = ["ADMIN", "CUSTOMER", "DRIVER", "RESTAURANT"]
    ROLE = dict(db.run(conn, f"select name, id from {AUTH}.roles"))
    if not ROLE:  # DB vừa được Flyway tạo, chưa có vai trò nào
        db.insert(conn, AUTH, "roles", [dict(id=i + 1, name=n, description=n, active=True, created_at=u(now), created_by="sim") for i, n in enumerate(names)])
        ROLE = {n: i + 1 for i, n in enumerate(names)}
    if set(names) - set(ROLE):
        raise RuntimeError(f"{AUTH}.roles thiếu vai trò {set(names) - set(ROLE)}")
    have = {r[0] for r in db.run(conn, f"select config_key from {CONF}.system_configuration")}
    db.insert(conn, CONF, "system_configuration", [dict(config_key=k, config_value=v, description=d, updated_at=u(now)) for k, v, d in SYSTEM_CONFIG if k not in have])
    users, uid = [], 0

    def add_user(name, email, role, age=30, male=True, phone=None):
        nonlocal uid
        uid += 1
        users.append(dict(id=uid, name=name, email=email, password=pw, role_id=ROLE[role], is_active=True, account_blocked=False, age=age, gender="MALE" if male else "FEMALE",
                          address="TP. Thủ Đức", phone_number=phone or f"09{int(rng.integers(10000000, 99999999))}", created_at=u(now), created_by="sim"))
        return uid
    add_user("Quản trị Eatzy", "admin@eatzy.test", "ADMIN")
    owners = {}
    for r in sim.R:
        owners[r["id"]] = add_user(f"Chủ quán {r['name']}", f"owner.{r['key'].replace('_', '')}@eatzy.test", "RESTAURANT", 38)
    for d in sim.drivers:
        d["uid"] = add_user(d["name"], f"driver{d['idx'] + 1:03d}@eatzy.test", "DRIVER", int(rng.integers(21, 45)))
    for c in sim.customers:
        c["uid"] = add_user(c["name"], f"khach{c['idx'] + 1:04d}@eatzy.test", "CUSTOMER", c["age"], c["male"])
    db.insert(conn, AUTH, "users", users)
    if "admin_areas" in db.columns(conn, AUTH, "users"):  # để trống thì quản trị viên không thấy trang nào
        db.run(conn, f"update {AUTH}.users set admin_areas='ALL' where role_id=%s", (ROLE["ADMIN"],))
    db.insert(conn, AUTH, "customer_profiles", [dict(id=c["idx"] + 1, user_id=c["uid"], hometown="TP.HCM", date_of_birth=date(2026 - c["age"], 6, 15)) for c in sim.customers])
    phone = {x["id"]: x["phone_number"] for x in users}
    for c in sim.customers:
        c["address"] = f"{int(rng.integers(1, 200))} đường nội khu {c['cluster']}, TP. Thủ Đức"
    db.insert(conn, AUTH, "addresses", [dict(id=c["idx"] + 1, customer_id=c["uid"], label="Nhà", latitude=round(c["lat"], 6), longitude=round(c["lon"], 6),
                                             address_line=c["address"]) for c in sim.customers])
    st = 1  # StatusEnum.APPROVED (enum lưu theo thứ tự: PENDING=0, APPROVED=1, REJECTED=2)
    db.insert(conn, AUTH, "driver_profiles", [dict(id=d["idx"] + 1, user_id=d["uid"], status="OFFLINE", vehicle_type="MOTORBIKE", vehicle_brand=d["veh"].split()[0],
                                                   vehicle_model=d["veh"], vehicle_license_plate=f"59-X{int(rng.integers(1000, 9999))}", cod_limit=2000000, average_rating=0,
                                                   completed_trips=0, **driver_documents(d), national_id_status=st, driver_license_status=st, vehicle_registration_status=st,
                                                   vehicle_insurance_status=st, criminal_record_status=st, profile_photo_status=st, vehicle_photo_status=st,
                                                   bank_account_status=st) for d in sim.drivers])
    # loại quán
    types = list(world.TYPE_NAME)
    db.insert(conn, REST, "restaurant_types", [dict(id=i + 1, name=world.TYPE_NAME[t], slug=slug(world.TYPE_NAME[t]), display_order=i + 1) for i, t in enumerate(types)])
    db.insert(conn, REST, "restaurants", [dict(id=r["id"], name=r["name"], slug=slug(r["name"]), owner_id=owners[r["id"]], status="OPEN", address=f"Cụm {r['cluster']}, TP. Thủ Đức",
                                               latitude=round(r["lat"], 6), longitude=round(r["lon"], 6), commission_rate=rules(conn).restaurant_pct, average_rating=0, one_star_count=0,
                                               two_star_count=0, three_star_count=0, four_star_count=0, five_star_count=0,
                                               contact_phone=f"028{int(rng.integers(30000000, 39999999))}", description=f"{world.TYPE_NAME[r['type']]} tại {r['cluster']}",
                                               schedule=f"{r['open'][0]}-{r['open'][1]} hằng ngày") for r in sim.R])
    db.insert(conn, REST, "restaurant_restaurant_type", [dict(restaurant_id=r["id"], restaurant_type_id=types.index(r["type"]) + 1) for r in sim.R])
    # danh mục, món, tuỳ chọn
    cats, dishes, groups, opts = [], [], [], []
    cid = gid = oid = 0
    opt_ids = {}
    final_open = {}
    for r in sim.R:
        cat_ids = {}
        for d in sim.dishes[r["id"]]:
            if d["cat"] not in cat_ids:
                cid += 1
                cat_ids[d["cat"]] = cid
                cats.append(dict(id=cid, name=d["cat"], slug=f"{slug(d['cat'])}-{r['id']}", display_order=len(cat_ids), restaurant_id=r["id"]))
            cur = sim.dish_price(d, date(2026, 12, 31), 12)
            dishes.append(dict(id=d["id"], name=d["name"], description=f"{d['name']} - {r['name']}", price=cur, restaurant_id=r["id"], category_id=cat_ids[d["cat"]],
                               availability_quantity=0 if d["perish"] != "LOW" else 999, image_url=None, cost_price=d["cost"], perishability=d["perish"],
                               salvage_rate=d["salv"], batch_size=1, max_daily_qty=None, prep_time_minutes=d["cx"], dish_type=d["dtype"], active=True,
                               stock_updated_at=u(datetime(end.year, end.month, end.day, 6, 0))))
            if d["dtype"] in ("tra_sua", "tra_trai_cay", "sinh_to"):
                gid += 1
                groups.append(dict(id=gid, group_name="Size", min_choices=0, max_choices=1, dish_id=d["id"]))
                oid += 1
                opts.append(dict(id=oid, name="Size L", price_adjustment=7000, is_available=True, group_id=gid))
                opt_ids[(d["id"], "Size L")] = oid
                gid += 1
                groups.append(dict(id=gid, group_name="Topping", min_choices=0, max_choices=2, dish_id=d["id"]))
                oid += 1
                opts.append(dict(id=oid, name="Thêm trân châu", price_adjustment=5000, is_available=True, group_id=gid))
                opt_ids[(d["id"], "Thêm trân châu")] = oid
    db.insert(conn, REST, "dish_categories", cats)
    db.insert(conn, REST, "dishes", dishes)
    db.insert(conn, REST, "menu_option_groups", groups)
    db.insert(conn, REST, "menu_options", opts)
    # nhà cung cấp, nguyên liệu, định mức, giờ mở cửa, ca
    sup_rows, ing_rows, bom_rows, hours_rows, shift_rows = [], [], [], [], []
    sid = 0
    for r in sim.R:
        sids = {}
        for k, (nm, lead, cut) in enumerate(world.SUPPLIERS):
            sid += 1
            sids[k] = sid
            sup_rows.append(dict(id=sid, restaurant_id=r["id"], name=nm, phone="0900000000", lead_time_days=lead, order_cutoff_time=cut, note=None))
        for n in sim.ing[r["id"]].values():
            ing_rows.append(dict(id=n["id"], restaurant_id=r["id"], name=n["name"], unit=n["unit"], unit_cost=n["unit_cost"], shelf_life_days=n["shelf"], pack_size=n["pack"],
                                 min_order_qty=n["minq"], supplier_id=sids[n["sup"]], safety_days=2, active=True))
        for d in sim.dishes[r["id"]]:
            for nm, q in d["bom"].items():
                bom_rows.append(dict(dish_id=d["id"], ingredient_id=sim.ing[r["id"]][nm]["id"], qty_per_portion=q, waste_pct=0.03))
        for dow in range(1, 8):
            hours_rows.append(dict(restaurant_id=r["id"], day_of_week=dow, open_time=r["open"][0], close_time=r["open"][1], seq=0))
        for role, hc, wage in world.SHIFTS[r["type"]]:
            for dow in range(1, 8):
                shift_rows.append(dict(restaurant_id=r["id"], day_of_week=dow, start_time=r["open"][0], end_time=r["open"][1], role=role, headcount=hc, hourly_wage=wage))
    for t, rows in (("suppliers", sup_rows), ("ingredients", ing_rows), ("dish_ingredients", bom_rows), ("opening_hours", hours_rows), ("staff_shifts", shift_rows)):
        db.insert(conn, REST, t, rows)
    # voucher chiến dịch (sinh ở run) -> ghi sau khi chạy
    return dict(owners=owners, opt_ids=opt_ids, phone=phone, users=[x["id"] for x in users])


def demo_vouchers(end):
    """Mã còn hạn để đặt đơn thử. Áp dụng cho mọi quán nên không lẫn vào phân tích khuyến mãi riêng của từng quán."""
    today = max(datetime.now().date(), end)
    common = dict(usage_limit_per_user=config.VOUCHER_PER_USER, start_date=u(datetime(today.year, today.month, today.day)), end_date=u(datetime(today.year, today.month, today.day) + timedelta(days=60)),
                  total_quantity=1000, remaining_quantity=1000, active=True, source="MANUAL")
    return [dict(common, code="EATZY20", description="Giảm 20% cho đơn từ 60.000đ, tối đa 30.000đ", discount_type="PERCENTAGE", discount_value=20, min_order_value=60000, max_discount_amount=30000),
            dict(common, code="FREESHIP15", description="Giảm 15.000đ phí giao cho đơn từ 50.000đ", discount_type="FREESHIP", discount_value=15000, min_order_value=50000, max_discount_amount=None)]


def load_results(conn, sim, o, ids, start, end):
    rng = np.random.default_rng(config.SEED + 8)
    rl, owners = rules(conn), ids["owners"]
    demo = [x["uid"] for x in sim.customers[:config.DEMO_ACCOUNTS] + sim.drivers[:config.DEMO_ACCOUNTS]]
    led, pays = money.build(o["orders"], owners, demo, rng, start, end, rl)
    # voucher và lượt dùng (đơn hủy thì trả lại lượt)
    vid = {c["code"]: i + 1 for i, c in enumerate(o["campaigns"])}
    vo, vres, per_user = [], [], {}
    for row in o["orders"]:
        if row["_vcode"]:
            v, used, cust = vid[row["_vcode"]], row["order_status"] == "DELIVERED", row["_cust"]["uid"]
            vo.append(dict(order_id=row["id"], voucher_id=v))
            vres.append(dict(active=used, customer_id=cust, order_id=row["id"], voucher_id=v))
            if used:
                per_user.setdefault(v, {})[cust] = per_user.get(v, {}).get(cust, 0) + 1
    vrows = []
    for c in o["campaigns"]:
        v, use = vid[c["code"]], per_user.get(vid[c["code"]], {})
        vrows.append(dict(id=v, code=c["code"], description=f"Giảm {c['pct']}% cho đơn từ {c['min']:,}đ".replace(",", "."), discount_type="PERCENTAGE", discount_value=c["pct"],
                          min_order_value=c["min"], max_discount_amount=c["cap"], usage_limit_per_user=config.VOUCHER_PER_USER if max(use.values(), default=0) <= config.VOUCHER_PER_USER else 20,
                          start_date=u(datetime(c["start"].year, c["start"].month, c["start"].day)), end_date=u(datetime(c["end"].year, c["end"].month, c["end"].day, 23, 59)),
                          total_quantity=5000, remaining_quantity=5000 - sum(use.values()), active=c["end"] > end, source="MANUAL"))
    db.insert(conn, PAY, "vouchers", vrows + [dict(v, id=len(vrows) + 1 + k) for k, v in enumerate(demo_vouchers(end))])
    db.insert(conn, PAY, "voucher_restaurant", [dict(voucher_id=vid[c["code"]], restaurant_id=c["rid"]) for c in o["campaigns"]])
    # đơn
    orders, earn, trips, resv, held, held_items = [], [], [], [], [], []
    items_of = {}
    for i in o["items"]:
        items_of.setdefault(i["order_id"], []).append(i)
    time_cols = ("created_at", "preparing_at", "accepted_at", "assigned_at", "ready_at", "picked_up_at", "delivered_at", "rejected_at", "cancelled_at")
    for row in o["orders"]:
        r = {k: v for k, v in row.items() if not k.startswith("_")}
        cust, drv, oid, done = row["_cust"], row["_drv"], row["id"], row["order_status"] == "DELIVERED"
        key = str(uuid.uuid5(uuid.NAMESPACE_URL, f"eatzy-sim/{config.SEED}/{oid}"))
        r.update(customer_id=cust["uid"], driver_id=drv["uid"] if drv else None, delivery_address=cust["address"], customer_name_snapshot=cust["name"],
                 customer_phone_snapshot=ids["phone"][cust["uid"]], restaurant_name_snapshot=row["_r"]["name"], restaurant_owner_id=owners[row["restaurant_id"]],
                 restaurant_earning_snapshot=row["_rest_net"], driver_earning_snapshot=row["_drv_net"], request_key=key,
                 request_fingerprint=hashlib.sha256(key.encode()).hexdigest())
        for k in time_cols:
            r[k] = u(r.get(k))
        orders.append(r)
        held.append(dict(order_id=oid, restaurant_id=row["restaurant_id"], state="CONSUMED" if done else "RELEASED", fingerprint=r["request_fingerprint"], created_at=r["created_at"]))
        held_items += [dict(order_id=oid, dish_id=i["dish_id"], quantity=i["quantity"]) for i in items_of[oid]]
        if done:
            sub, fee, disc = money.dec(row["subtotal"]), money.dec(row["delivery_fee"]), money.dec(row["discount_amount"])
            rc, dc = sub - row["_rest_net"], fee - row["_drv_net"]
            earn.append(dict(id=len(earn) + 1, order_id=oid, restaurant_id=row["restaurant_id"], driver_id=drv["uid"], delivery_fee=fee, order_subtotal=sub,
                             restaurant_commission_rate=rl.restaurant_pct / 100, restaurant_commission_amount=rc, restaurant_net_earning=row["_rest_net"],
                             driver_commission_rate=rl.driver_pct / 100, driver_commission_amount=dc, driver_net_earning=row["_drv_net"], platform_voucher_cost=disc,
                             platform_total_earning=rc + dc - disc, recorded_at=r["delivered_at"]))
            trips.append(dict(order_id=oid, driver_user_id=drv["uid"], completed_at=r["delivered_at"]))
            resv.append(dict(id=f"{drv['uid']}:{oid}", driver_user_id=drv["uid"], order_id=oid, status="COMPLETED"))
    db.insert(conn, ORD, "orders", orders)
    db.insert(conn, ORD, "voucher_order", vo)
    db.insert(conn, ORD, "order_earnings_summary", earn)
    db.insert(conn, AUTH, "driver_completed_trips", trips)
    db.insert(conn, AUTH, "driver_reservations", resv)
    db.insert(conn, REST, "stock_reservations", held)
    db.insert(conn, REST, "stock_reservation_items", held_items)
    items, iopts, oi = [], [], 0
    for i in o["items"]:
        # như OrderItemsValidationHandler: đơn giá là giá món; price_at_purchase là thành tiền gồm cả tuỳ chọn
        extra = sum(p for _, p in i["opts"])
        items.append(dict(id=i["id"], order_id=i["order_id"], dish_id=i["dish_id"], quantity=i["quantity"], dish_name_snapshot=i["dish"]["name"],
                          unit_price_snapshot=i["price_at_purchase"], price_at_purchase=(i["price_at_purchase"] + extra) * i["quantity"]))
        for nm, p in i["opts"]:
            oi += 1
            iopts.append(dict(id=oi, order_item_id=i["id"], menu_option_id=ids["opt_ids"].get((i["dish_id"], nm)), option_name=nm, price_at_purchase=p))
    db.insert(conn, ORD, "order_items", items)
    db.insert(conn, ORD, "order_item_options", iopts)
    # tiền
    db.insert(conn, PAY, "order_payments", [dict(p, created_at=u(p["created_at"]), expires_at=u(p["expires_at"])) for p in pays.values()])
    db.insert(conn, PAY, "voucher_reservations", vres)
    wallet = {x: k + 1 for k, x in enumerate(ids["users"])}
    db.insert(conn, PAY, "wallets", [dict(id=w, user_id=x, balance=led.balance[x]) for x, w in wallet.items()])
    db.insert(conn, PAY, "wallet_transactions", [dict(id=k + 1, wallet_id=wallet[x["user"]], amount=x["amount"], balance_after=x["balance_after"], order_id=x["order_id"],
                                                      transaction_type=x["transaction_type"], description=x["description"], status="SUCCESS", created_at=u(x["ts"]),
                                                      transaction_date=u(x["ts"])) for k, x in enumerate(led.rows)])
    # đánh giá
    revs = []
    for k, rv in enumerate(o["reviews"]):
        revs.append(dict(id=k + 1, order_id=rv["order_id"], customer_id=rv["_cust"]["uid"], review_target="restaurant", target_id=rv["restaurant_id"], target_name=rv["name"], rating=rv["rating"], comment=rv["comment"],
                         reply=rv["reply"], created_at=u(rv["created_at"]), restaurant_id=rv["restaurant_id"], replied_at=u(rv["replied_at"]), reply_source=rv["reply_source"]))
    # đánh giá tài xế (chỉ có sao): ít hơn và phần lớn 5 sao, trừ khi giao lâu; nằm sau các đánh giá quán nên không đổi mã đánh giá nào
    stars = {}
    for row in o["orders"]:
        if row["order_status"] == "DELIVERED" and rng.random() < .05:
            slow = row["delivered_at"] - row["created_at"] > timedelta(minutes=60)
            star = int(rng.choice([1, 2, 3, 4, 5], p=[.15, .15, .3, .25, .15] if slow else [.01, .01, .04, .17, .77]))
            stars.setdefault(row["_drv"]["uid"], []).append(star)
            revs.append(dict(id=len(revs) + 1, order_id=row["id"], customer_id=row["_cust"]["uid"], review_target="driver", target_id=row["_drv"]["uid"], target_name=row["_drv"]["name"],
                             rating=star, comment=None, reply=None, created_at=u(row["delivered_at"] + timedelta(minutes=8)), restaurant_id=row["restaurant_id"], replied_at=None, reply_source=None))
    db.insert(conn, INT, "reviews", revs)
    # điểm sao được service tính lại từ bảng projection mỗi khi có đánh giá mới
    for schema, target in ((REST, "restaurant"), (AUTH, "driver")):
        db.insert(conn, schema, "review_rating_projection", [dict(review_id=x["id"], target_id=x["target_id"], revision=0, rating=x["rating"]) for x in revs if x["review_target"] == target])
    # điểm sao của quán
    by = {}
    for rv in o["reviews"]:
        by.setdefault(rv["restaurant_id"], []).append(rv["rating"])
    with conn.cursor() as c:
        for rid, rs in by.items():
            cnt = [rs.count(i) for i in range(1, 6)]
            c.execute(f"update {REST}.restaurants set average_rating=%s, one_star_count=%s, two_star_count=%s, three_star_count=%s, four_star_count=%s, five_star_count=%s where id=%s",
                      (round(float(np.mean(rs)), 2), *cnt, rid))
        delivered = {}
        for row in o["orders"]:
            if row["order_status"] == "DELIVERED":
                delivered[row["_drv"]["uid"]] = delivered.get(row["_drv"]["uid"], 0) + 1
        for uidx, n in delivered.items():
            c.execute(f"update {AUTH}.driver_profiles set completed_trips=%s, average_rating=%s where user_id=%s", (n, round(float(np.mean(stars.get(uidx, [0]))), 2), uidx))
        # tồn món hôm nay = lượng mở cửa của ngày cuối
        last = max(s[0] for s in o["snap"])
        for s in o["snap"]:
            if s[0] == last and sim.dishes[s[1]][0]["perish"] is not None:
                c.execute(f"update {REST}.dishes set availability_quantity=%s where id=%s", (s[3] if s[3] < 999 else 999, s[2]))
    conn.commit()
    # kho
    stx = []
    for t in o["stock_tx"]:
        stx.append(dict(t, ts=t["ts"], restaurant_id=t["restaurant_id"]))
    db.insert(conn, REST, "stock_transactions", stx)
    stocks = []
    for rid, m in o["ing_state"].items():
        for iid, st in m.items():
            stocks.append(dict(ingredient_id=iid, restaurant_id=rid, on_hand_qty=round(max(st["sys"], 0), 4), last_stocktake_at=None, updated_at=u(datetime(end.year, end.month, end.day) + timedelta(days=1))))
    db.insert(conn, REST, "ingredient_stock", stocks)
    # đáp án ẩn và bảng cho AI
    db.insert(conn, SIM, "sim_scenario", [dict(code=c, restaurant_key=k, restaurant_id=next(r["id"] for r in sim.R if r["key"] == k), from_date=a, to_date=b, description=d, trace=t)
                                          for c, k, a, b, d, t in scenarios.LIST])
    lost = {}
    for rid, day, h, did, q in o["lost"]:
        lost[(day, rid, did)] = lost.get((day, rid, did), 0) + q
    db.insert(conn, SIM, "sim_lost_demand", [dict(day=k[0], restaurant_id=k[1], dish_id=k[2], lost_qty=v) for k, v in lost.items()])
    db.insert(conn, SIM, "sim_price_history", [dict(dish_id=a, from_date=b, price=c) for a, b, c in sim.price_hist])
    db.insert(conn, SIM, "sim_true_bom", [dict(dish_id=k[0], ingredient_id=k[1], true_qty=v) for k, v in sim.true_bom.items()])
    db.insert(conn, SIM, "sim_elasticity", [dict(dish_id=d["id"], epsilon=d["eps"], dish_type=d["dtype"]) for ds in sim.dishes.values() for d in ds])
    db.insert(conn, SIM, "sim_review_truth", [dict(review_id=i + 1, restaurant_id=rid, aspect=a, polarity=p, issue_code=c) for i, rid, a, p, c in o["review_truth"]])
    db.insert(conn, SIM, "sim_restaurant", [dict(restaurant_id=r["id"], restaurant_key=r["key"], type=r["type"], role="MAIN", tone=r["tone"], base_orders_per_day=r["B"]) for r in sim.R])
    db.insert(conn, AI, "browse_hourly", [dict(restaurant_id=a, day=b, hour=c, views=d, orders=e, is_open=f) for a, b, c, d, e, f in o["browse"]])
    db.insert(conn, AI, "dish_stock_snapshot", [dict(day=a, restaurant_id=b, dish_id=c, open_qty=d, sold_qty=e, soldout_hour=f, close_qty=g) for a, b, c, d, e, f, g, _l in o["snap"]])
    # lịch sự kiện công khai (đầu vào cho AI, như thời tiết): lịch bóng đá TỰ ĐẶT, ghi rõ nguồn SIMULATED; hiệu ứng ẩn chỉ nằm ở scenarios.UPLIFT
    db.insert(conn, AI, "event", [dict(id=i + 1, type="FOOTBALL", name=nm, start_at=u(datetime(d.year, d.month, d.day) + timedelta(minutes=k)),
                                       end_at=u(datetime(d.year, d.month, d.day) + timedelta(minutes=k + 120)), importance=imp, scope="CITY", source="SIMULATED",
                                       external_id=f"sim-{d.isoformat()}") for i, (d, k, imp, nm) in enumerate(scenarios.MATCHES)])
    db.insert(conn, AI, "dish_stock_event", [dict(restaurant_id=a, dish_id=b, ts=u(c), available_qty=d, delta=e, reason=f) for a, b, c, d, e, f in o["dish_stock_ev"]])
