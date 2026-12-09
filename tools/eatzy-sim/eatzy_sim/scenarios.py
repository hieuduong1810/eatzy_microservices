"""Sự cố cài sẵn S1–S14 (đáp án ẩn). Ghi vào eatzy_sim_db.sim_scenario; AI không được đọc."""
from datetime import date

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
    ("S12", "com_b", D(2026, 9, 1), D(2026, 12, 31), "Nhu cầu khuya nhưng quán đóng 21:00", "Lượt xem khi đóng cửa cao T6, T7"),
    ("S13", "com_g", D(2026, 9, 1), D(2026, 12, 31), "Khung 14-16h gần như không có đơn", "Giờ lỗ"),
    ("S14", "com_b", D(2026, 11, 8), D(2026, 12, 31), "Đổi nhà cung cấp nước mắm, sườn mặn", "TASTE/TOO_SALTY tăng từ 9/11"),
]
# S10 (trận bóng) và S11 (xu hướng loại món toàn khu) được ghi riêng ở engine/market (xem README)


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
    if rid == "tra_d" and (D(2026, 9, 14) <= d <= D(2026, 9, 20) or D(2026, 10, 12) <= d <= D(2026, 10, 18)):
        e["order_mult"] *= 1.25
    return e
