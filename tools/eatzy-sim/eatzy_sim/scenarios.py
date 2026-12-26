"""Sự cố cài sẵn S1–S14 (đáp án ẩn). Ghi vào eatzy_sim_db.sim_scenario; AI không được đọc."""
from datetime import date, timedelta

D = date
# (mã, quán, từ, đến, mô tả, dấu vết)
LIST = [
    ("S1", "ga_a", D(2026, 10, 5), D(2026, 10, 18), "Đổi nhà cung cấp hộp, sốt hay đổ", "PACKAGING tiêu cực ~25%, rating giảm"),
    ("S2", "com_b", D(2026, 10, 20), D(2026, 12, 31), "Tăng giá món đặc trưng 15%", "Số phần món đó giảm ~12%"),
    ("S3", "bun_c", D(2026, 11, 2), D(2026, 11, 15), "Đầu bếp mới, nước dùng nhạt", "TASTE tiêu cực tăng"),
    ("S4", "tra_d", D(2026, 9, 14), D(2026, 9, 20), "Nắng nóng kéo dài (đợt 1; đợt 2 12-18/10)", "Hết hàng buổi chiều, nhu cầu bị che"),
    ("S5", "an_e", D(2026, 10, 26), D(2026, 11, 1), "Tuần thi: đơn khuya tăng, bếp quá tải (lặp 1-7/12)", "Chế biến chậm, DELIVERY/SERVICE tiêu cực"),
    ("S6", "lau_f", D(2026, 9, 1), D(2026, 12, 31), "Ngày mưa lớn thiếu tài xế", "Giao chậm, hủy đơn tăng"),
    ("S7", "com_g", D(2026, 11, 16), D(2026, 12, 31), "Combo trưa giảm 10%", "Đơn trưa tăng ~18%"),
    ("S8", "chay_h", D(2026, 9, 1), D(2026, 12, 31), "Rằm và mùng 1 nhu cầu đột biến", "Hết hàng trước 12h"),
    ("S9", "ga_a", D(2026, 11, 23), D(2026, 12, 31), "Thất thoát gà 8% ngoài định mức", "Kiểm kê âm 29/11, 6/12"),
    ("S10", "ga_a", D(2026, 9, 5), D(2026, 12, 31), "Tối có trận bóng lớn: khách đặt khi xem (+20% đến +35% quanh giờ đá)", "Đơn tăng trong khung [-60, +120] phút, giảm nhẹ 15 phút trước giờ đá"),
    ("S10", "pizza_e", D(2026, 9, 5), D(2026, 12, 31), "Tối có trận bóng lớn: khách đặt khi xem (+20% đến +35% quanh giờ đá)", "Đơn tăng trong khung [-60, +120] phút, giảm nhẹ 15 phút trước giờ đá"),
    ("S10", "an_e", D(2026, 9, 5), D(2026, 12, 31), "Tối có trận bóng lớn: khách đặt khi xem (+20% đến +35% quanh giờ đá)", "Đơn tăng trong khung [-60, +120] phút, giảm nhẹ 15 phút trước giờ đá"),
    ("S10", "an_h", D(2026, 9, 5), D(2026, 12, 31), "Tối có trận bóng lớn: khách đặt khi xem (+20% đến +35% quanh giờ đá)", "Đơn tăng trong khung [-60, +120] phút, giảm nhẹ 15 phút trước giờ đá"),
    ("S12", "com_b", D(2026, 9, 1), D(2026, 12, 31), "Nhu cầu khuya nhưng quán đóng 21:00", "Lượt xem khi đóng cửa cao T6, T7"),
    ("S13", "com_g", D(2026, 9, 1), D(2026, 12, 31), "Khung 14-16h gần như không có đơn", "Giờ lỗ"),
    ("S14", "com_b", D(2026, 11, 8), D(2026, 12, 31), "Đổi nhà cung cấp nước mắm, sườn mặn", "TASTE/TOO_SALTY tăng từ 9/11"),
]
# S11 (xu hướng loại món toàn khu) được cài trong engine (chọn món); S10 (bóng đá) cài ở đây qua football_factor.

# ---- S10: lịch bóng đá. KHÔNG phải lịch thật (không có khóa football-data.org): lịch tự đặt theo nhịp Ngoại hạng Anh,
# tối thứ Bảy 20:00 và Chủ nhật 19:30 giờ Việt Nam, 9 trận độ lớn 3 (rất lớn) / 2 (lớn) / 1 (thường) cố định bên dưới.
FOOTBALL_KEYS = ("ga_a", "pizza_e", "an_e", "an_h")  # nhóm gà rán, pizza, ăn vặt; cơm văn phòng không đổi
UPLIFT = {1: 0.20, 2: 0.27, 3: 0.35}                  # hiệu ứng ẩn theo độ lớn trận
BIG = {D(2026, 9, 19): 3, D(2026, 10, 24): 3, D(2026, 11, 28): 3, D(2026, 12, 5): 3,
       D(2026, 9, 26): 2, D(2026, 10, 3): 2, D(2026, 10, 17): 2, D(2026, 11, 7): 2, D(2026, 11, 21): 2, D(2026, 10, 11): 2, D(2026, 11, 8): 2, D(2026, 12, 6): 2}


# trận ngày thường (đội tuyển, cúp): (ngày, giờ đá phút, độ lớn)
WEEKDAY = [(D(2026, 9, 8), 19 * 60 + 30, 3), (D(2026, 10, 13), 19 * 60 + 30, 3), (D(2026, 11, 12), 20 * 60, 2), (D(2026, 11, 17), 19 * 60 + 30, 2)]


def football_matches():
    """[(ngày, phút trong ngày của giờ đá, độ lớn, tên)]. Chỉ các tối có trận mới có dòng ở đây: trận lớn (BIG), trận thường (độ lớn 1) ở
    thứ Bảy tuần chẵn và Chủ nhật tuần thứ 3k, và 4 trận ngày thường; các tối còn lại không có trận."""
    out, d, wk = [], D(2026, 9, 5), 0
    while d <= D(2026, 12, 6):
        if d.weekday() == 5 and (d in BIG or wk % 2 == 0):
            out.append((d, 20 * 60, BIG.get(d, 1), f"Vòng {wk + 1}: trận tối thứ Bảy"))
        elif d.weekday() == 6:
            if d in BIG or wk % 3 == 0:
                out.append((d, 19 * 60 + 30, BIG.get(d, 1), f"Vòng {wk + 1}: trận tối Chủ nhật"))
            wk += 1
        d += timedelta(days=1)
    out += [(d, k, imp, "Trận đội tuyển / cúp ngày thường") for d, k, imp in WEEKDAY]
    return sorted(out)


MATCHES = football_matches()
_BY_DAY = {}
for _d, _k, _imp, _nm in MATCHES:
    _BY_DAY.setdefault(_d, []).append((_k, _imp))


def football_factor(rid, d, hour):
    """Hệ số đơn trung bình trong giờ `hour` của ngày d: +20/27/35% trong [-60, +120] phút quanh giờ đá, ×0.9 trong 15 phút trước giờ đá."""
    if rid not in FOOTBALL_KEYS:
        return 1.0
    tot = 0.0
    for m in range(60):
        minute = hour * 60 + m
        f = 1.0
        for off, dd in ((0, d), (1440, d - timedelta(days=1))):
            for kick, imp in _BY_DAY.get(dd, ()):
                rel = minute + off - kick
                if -15 <= rel < 0:
                    f = 0.9
                elif -60 <= rel <= 120:
                    f = max(f, 1.0 + UPLIFT[imp]) if f >= 1.0 else f
        tot += f
    return tot / 60.0


def in_range(code, rid, d):
    for c, r, a, b, *_ in LIST:
        if c == code and r == rid and a <= d <= b:
            return True
    return False


def effects(rid, d, hour):
    """Trả về dict: order_mult, quality, issue (aspect->xác suất cộng thêm), prep_mult"""
    e = {"order_mult": 1.0, "quality": 0.0, "issue": {}, "prep_mult": 1.0, "driver_short": 0.0}
    if in_range("S1", rid, d):
        e["issue"]["PACKAGING"] = 0.22
        e["quality"] -= 0.15
        if (d - D(2026, 10, 5)).days >= 5:
            e["order_mult"] *= 0.9
    if in_range("S3", rid, d):
        e["issue"]["TASTE"] = 0.20
        e["quality"] -= 0.1
    if in_range("S5", rid, d) or (rid == "an_e" and D(2026, 12, 1) <= d <= D(2026, 12, 7)):
        if hour >= 21 or hour <= 1:
            e["order_mult"] *= 1.35
            e["prep_mult"] *= 1.4
            e["issue"]["DELIVERY"] = 0.10
            e["issue"]["SERVICE"] = 0.06
    if in_range("S7", rid, d) and 11 <= hour <= 13:
        e["order_mult"] *= 1.18
    if in_range("S14", rid, d):
        e["issue"]["TOO_SALTY"] = 0.18
        e["quality"] -= 0.05
    if rid in FOOTBALL_KEYS:
        e["order_mult"] *= football_factor(rid, d, hour)
    if rid == "tra_d" and (D(2026, 9, 14) <= d <= D(2026, 9, 20) or D(2026, 10, 12) <= d <= D(2026, 10, 18)):
        e["order_mult"] *= 1.25
    return e
