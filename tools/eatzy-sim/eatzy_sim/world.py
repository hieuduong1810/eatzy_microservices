"""Thế giới mô phỏng: loại quán, quán (tên hư cấu), món, nguyên liệu, định mức (docs/ai-advisor/03, 15)."""
import numpy as np

# Hệ số thời tiết theo loại quán: (mưa nhẹ, mưa vừa/lớn, nóng >=33C, mát <=25C)
WX = {"com": (1.10, 1.20, 0.95, 1.00), "bun": (1.20, 1.35, 0.85, 1.15), "ga": (1.10, 1.15, 1.00, 1.05),
      "tra": (0.90, 0.80, 1.35, 0.90), "anvat": (1.05, 1.00, 1.10, 1.00), "lau": (1.25, 1.40, 0.80, 1.20),
      "chay": (1.05, 1.10, 0.95, 1.05), "banhmi": (1.05, 1.05, 0.95, 1.05)}
DOW = {  # thứ Hai=0 ... Chủ nhật=6
    "com": [1.05, 1.05, 1.05, 1.05, 1.0, 0.8, 0.8], "bun": [1, 1, 1, 1, 1.05, 1.1, 1.1], "ga": [0.9, 0.9, 0.95, 1.0, 1.15, 1.3, 1.3],
    "tra": [0.95, 0.95, 1.0, 1.0, 1.1, 1.15, 1.1], "anvat": [1, 1, 1, 1.05, 1.15, 1.15, 1.0], "lau": [0.85, 0.85, 0.9, 0.95, 1.2, 1.35, 1.3],
    "chay": [1, 1, 1, 1, 1, 1.05, 1.05], "banhmi": [1.05, 1.05, 1.05, 1.05, 1.0, 0.9, 0.9]}
# Đường cong theo giờ (điểm neo), chuẩn hóa tổng bằng 1
_H = {"com": {6: .3, 10: 1, 11: 6, 12: 8, 13: 3, 14: .3, 17: 2, 18: 4, 19: 3, 20: 1, 21: .3},
      "bun": {6: 3, 7: 5, 8: 3, 11: 3, 12: 4, 13: 1.5, 17: 3, 18: 5, 19: 4, 20: 2, 21: .5},
      "ga": {11: 1.5, 12: 2.5, 13: 1.5, 16: 1.5, 17: 3, 18: 6, 19: 7, 20: 6, 21: 4, 22: 2},
      "tra": {8: 1, 10: 2, 12: 3, 14: 5, 15: 6, 16: 6, 17: 5, 18: 4, 19: 3, 20: 2.5, 21: 1.5, 22: .8},
      "anvat": {10: 1, 14: 2, 16: 3, 17: 3, 18: 3, 19: 4, 20: 5, 21: 5, 22: 4, 23: 2.5, 0: 1},
      "lau": {11: 1, 12: 2, 17: 3, 18: 6, 19: 8, 20: 7, 21: 4, 22: 2},
      "chay": {10: 1, 11: 5, 12: 7, 13: 3, 17: 3, 18: 4, 19: 2},
      "banhmi": {6: 6, 7: 9, 8: 5, 9: 2, 11: 2, 12: 2, 17: 2, 18: 2}}


def hour_curve(t):
    w = np.full(24, 0.02)
    for h, v in _H[t].items():
        w[h] = v
    return w / w.sum()


HOURS = {  # giờ mở cửa mặc định (mở, đóng), đóng nhỏ hơn mở nghĩa là qua đêm
    "com": ("10:00", "21:00"), "bun": ("06:00", "21:30"), "ga": ("10:30", "22:30"), "tra": ("08:00", "22:30"),
    "anvat": ("10:00", "00:30"), "lau": ("10:30", "22:30"), "chay": ("10:00", "19:30"), "banhmi": ("06:00", "19:00")}
TYPE_NAME = {"com": "Cơm", "bun": "Bún, phở, hủ tiếu", "ga": "Gà rán & đồ ăn nhanh", "tra": "Trà sữa & đồ uống",
             "anvat": "Ăn vặt", "lau": "Lẩu & nướng", "chay": "Chay", "banhmi": "Bánh mì & đồ sáng"}
SHIFTS = {"com": [("KITCHEN", 2, 28000), ("PACKING", 1, 24000)], "bun": [("KITCHEN", 2, 28000), ("PACKING", 1, 24000)],
          "ga": [("KITCHEN", 3, 30000), ("PACKING", 2, 24000)], "tra": [("KITCHEN", 2, 26000), ("PACKING", 1, 24000)],
          "anvat": [("KITCHEN", 2, 26000), ("PACKING", 1, 24000)], "lau": [("KITCHEN", 3, 30000), ("PACKING", 1, 24000)],
          "chay": [("KITCHEN", 2, 26000)], "banhmi": [("KITCHEN", 2, 24000)]}

# (id, tên hư cấu, loại, cụm, đơn/ngày cơ sở, chất lượng nền, giọng chủ quán)
RESTAURANTS = [
    ("com_a", "Cơm Tấm Sườn Bà Tư", "com", "Linh Trung", 46, 4.35, "friendly"),
    ("com_b", "Cơm Tấm Cô Ba Sài Gòn", "com", "Linh Xuân", 42, 4.40, "friendly"),
    ("com_g", "Cơm Văn Phòng Hương Quê", "com", "Hiệp Phú", 40, 4.30, "formal"),
    ("bun_c", "Bún Bò Huế Mệ Sáu", "bun", "Tân Lập", 38, 4.45, "friendly"),
    ("pho_d", "Phở Bò Gia Truyền Hai Lúa", "bun", "Linh Trung", 34, 4.35, "formal"),
    ("ga_a", "Gà Rán Giòn Tan", "ga", "Linh Trung", 52, 4.25, "casual"),
    ("pizza_e", "Pizza Lò Củi Nhà Ý", "ga", "Đông Hòa", 30, 4.20, "casual"),
    ("tra_d", "Trà Sữa Mây Xanh", "tra", "Linh Trung", 66, 4.30, "casual"),
    ("tra_e", "Trà Trái Cây Nắng Mai", "tra", "Linh Xuân", 50, 4.35, "friendly"),
    ("tra_f", "Hồng Trà Phố Đêm", "tra", "Tân Lập", 44, 4.20, "casual"),
    ("an_e", "Ăn Vặt Cổng Trường", "anvat", "Linh Trung", 48, 4.30, "casual"),
    ("an_h", "Bánh Tráng Xiên Que Út Mập", "anvat", "Đông Hòa", 36, 4.25, "friendly"),
    ("lau_f", "Lẩu Thái Phần Ấm Bụng", "lau", "Linh Xuân", 28, 4.40, "friendly"),
    ("chay_h", "Quán Chay An Lạc", "chay", "Hiệp Phú", 22, 4.55, "formal"),
    ("bm_k", "Bánh Mì & Xôi Sáng Sớm", "banhmi", "Tân Lập", 44, 4.35, "friendly"),
]
CLUSTERS = {"Linh Trung": (10.8710, 106.7900), "Linh Xuân": (10.8800, 106.7700), "Đông Hòa": (10.8890, 106.7850),
            "Tân Lập": (10.8780, 106.8060), "Hiệp Phú": (10.8490, 106.7780)}

# Nguyên liệu mỗi loại: tên -> (đơn vị, đơn giá/đơn vị, hạn dùng (ngày), quy cách gói, tối thiểu, nhóm NCC)
ING = {
    "com": {"Sườn heo": ("g", 0.17, 3, 1000, 3000, 0), "Gạo": ("g", 0.022, 90, 10000, 10000, 1), "Trứng": ("cái", 3200, 14, 30, 60, 1),
            "Nước mắm": ("ml", 0.05, 180, 1000, 2000, 2), "Gà ta": ("g", 0.13, 3, 1000, 3000, 0), "Rau dưa": ("g", 0.03, 3, 1000, 2000, 1), "Cá": ("g", 0.1, 2, 1000, 2000, 0)},
    "bun": {"Xương bò": ("g", 0.09, 3, 1000, 5000, 0), "Bún tươi": ("g", 0.02, 2, 1000, 5000, 1), "Thịt bò": ("g", 0.28, 3, 1000, 3000, 0),
            "Giò heo": ("g", 0.16, 3, 1000, 2000, 0), "Rau sống": ("g", 0.03, 2, 1000, 2000, 1)},
    "ga": {"Ức gà": ("g", 0.09, 3, 1000, 5000, 0), "Đùi gà": ("g", 0.08, 3, 1000, 5000, 0), "Bột chiên": ("g", 0.05, 120, 1000, 5000, 1),
           "Dầu ăn": ("ml", 0.04, 180, 1000, 5000, 1), "Khoai tây": ("g", 0.04, 14, 1000, 5000, 1), "Sốt cay": ("ml", 0.12, 60, 1000, 2000, 2),
           "Bột pizza": ("g", 0.03, 60, 1000, 5000, 1), "Phô mai": ("g", 0.22, 21, 1000, 2000, 2), "Hộp giấy": ("cái", 900, 365, 100, 200, 3)},
    "tra": {"Trà": ("g", 0.4, 180, 500, 1000, 2), "Sữa": ("ml", 0.03, 10, 1000, 5000, 1), "Trân châu": ("g", 0.05, 4, 1000, 3000, 1),
            "Trái cây": ("g", 0.05, 4, 1000, 3000, 0), "Đường": ("g", 0.02, 180, 1000, 5000, 1), "Ly nắp": ("cái", 1400, 365, 100, 300, 3)},
    "anvat": {"Bánh tráng": ("g", 0.06, 60, 500, 2000, 1), "Xiên que": ("cái", 1800, 5, 50, 100, 0), "Trứng cút": ("cái", 600, 14, 100, 200, 1),
              "Sa tế": ("g", 0.09, 60, 500, 1000, 2), "Khô bò": ("g", 0.3, 60, 500, 1000, 2)},
    "lau": {"Nước lẩu Thái": ("ml", 0.04, 5, 1000, 5000, 2), "Hải sản": ("g", 0.2, 2, 1000, 3000, 0), "Thịt bò": ("g", 0.28, 3, 1000, 3000, 0),
            "Rau nhúng": ("g", 0.03, 2, 1000, 3000, 1), "Mì": ("g", 0.03, 30, 1000, 3000, 1)},
    "chay": {"Đậu hũ": ("g", 0.03, 3, 1000, 3000, 0), "Nấm": ("g", 0.08, 4, 1000, 2000, 0), "Gạo": ("g", 0.022, 90, 10000, 10000, 1),
             "Bún tươi": ("g", 0.02, 2, 1000, 3000, 1), "Rau củ": ("g", 0.03, 3, 1000, 3000, 0)},
    "banhmi": {"Bánh mì": ("cái", 1800, 1, 50, 100, 1), "Pate": ("g", 0.15, 7, 500, 1000, 2), "Thịt nguội": ("g", 0.2, 5, 500, 1000, 0),
               "Gạo nếp": ("g", 0.03, 90, 10000, 10000, 1), "Rau dưa": ("g", 0.03, 2, 1000, 2000, 1), "Trứng": ("cái", 3200, 14, 30, 60, 1)},
}
SUPPLIERS = [("Chợ đầu mối Thủ Đức", 1, "16:00"), ("Cửa hàng gạo & khô Minh Phát", 2, "17:00"), ("Công ty gia vị Hương Việt", 3, "15:00"), ("Bao bì Xanh", 4, "15:00")]


def _scale_ing():
    """Đơn giá nhập lưu theo nghìn đồng/g (đã chia 1000) cho đơn vị g, ml; quy về VND/đơn vị cho thực tế (~700 đ/g ứng với 700 nghìn/kg thịt)."""
    for t in ING.values():
        for k, v in list(t.items()):
            if v[0] in ("g", "ml"):
                t[k] = (v[0], round(v[1] * 700, 2)) + tuple(v[2:])


_scale_ing()


def D(name, cat, price, cost, perish, salv, cx, pop, eps, hot, rain, cool, dtype, bom):
    return dict(name=name, cat=cat, price=price, cost=cost, perish=perish, salv=salv, cx=cx, pop=pop, eps=eps,
                aff=(hot, rain, cool), dtype=dtype, bom=bom)


DISHES = {
    "com": [
        D("Cơm sườn nướng", "Cơm", 42000, .36, "MEDIUM", .1, 6, 1.6, -.8, 0, .05, 0, "com_suon", {"Sườn heo": 140, "Gạo": 200, "Nước mắm": 10, "Rau dưa": 40}),
        D("Cơm sườn bì chả", "Cơm", 52000, .38, "MEDIUM", .1, 7, 1.2, -.7, 0, .05, 0, "com_suon", {"Sườn heo": 140, "Gạo": 200, "Trứng": 0.5, "Nước mắm": 10}),
        D("Cơm gà xối mỡ", "Cơm", 45000, .34, "MEDIUM", .1, 6, 1.3, -.9, 0, 0, 0, "com_ga", {"Gà ta": 200, "Gạo": 200, "Rau dưa": 40}),
        D("Cơm gà nướng", "Cơm", 48000, .35, "MEDIUM", .1, 7, .9, -.9, 0, 0, 0, "com_ga", {"Gà ta": 200, "Gạo": 200, "Nước mắm": 8}),
        D("Cơm cá kho", "Cơm", 40000, .33, "MEDIUM", .1, 5, .5, -1.0, 0, .1, .05, "com_ca", {"Cá": 150, "Gạo": 200, "Nước mắm": 15}),
        D("Cơm trứng chiên", "Cơm", 32000, .30, "LOW", .3, 4, .7, -1.1, 0, 0, 0, "com_chay", {"Trứng": 2, "Gạo": 200, "Rau dưa": 30}),
        D("Canh chua", "Món thêm", 20000, .32, "MEDIUM", .1, 3, .5, -.9, 0, .05, 0, "canh", {"Cá": 80, "Rau dưa": 60}),
        D("Trứng ốp la thêm", "Món thêm", 8000, .38, "LOW", .3, 2, .8, -1.0, 0, 0, 0, "them", {"Trứng": 1}),
    ],
    "bun": [
        D("Bún bò Huế đặc biệt", "Bún", 55000, .36, "HIGH", 0, 7, 1.6, -.6, -.1, .2, .1, "bun_bo", {"Xương bò": 250, "Bún tươi": 200, "Thịt bò": 90, "Giò heo": 60, "Rau sống": 40}),
        D("Bún bò Huế thường", "Bún", 45000, .35, "HIGH", 0, 6, 1.4, -.7, -.1, .2, .1, "bun_bo", {"Xương bò": 250, "Bún tươi": 200, "Thịt bò": 50, "Rau sống": 40}),
        D("Bún giò heo", "Bún", 48000, .36, "HIGH", 0, 6, .6, -.7, -.1, .15, .1, "bun_bo", {"Xương bò": 200, "Bún tươi": 200, "Giò heo": 120}),
        D("Phở bò tái", "Phở", 52000, .36, "HIGH", 0, 6, 1.5, -.6, -.15, .25, .15, "pho", {"Xương bò": 250, "Bún tươi": 180, "Thịt bò": 80, "Rau sống": 30}),
        D("Phở bò chín", "Phở", 50000, .35, "HIGH", 0, 6, 1.0, -.6, -.15, .25, .15, "pho", {"Xương bò": 250, "Bún tươi": 180, "Thịt bò": 80}),
        D("Phở đặc biệt", "Phở", 65000, .38, "HIGH", 0, 8, .8, -.5, -.15, .25, .15, "pho", {"Xương bò": 300, "Bún tươi": 200, "Thịt bò": 140}),
        D("Quẩy", "Món thêm", 8000, .4, "LOW", .2, 1, .7, -1.2, 0, .05, 0, "them", {}),
    ],
    "ga": [
        D("Gà sốt cay", "Gà rán", 59000, .34, "HIGH", 0, 7, 1.7, -1.3, 0, .05, 0, "ga_sot_cay", {"Đùi gà": 180, "Bột chiên": 60, "Dầu ăn": 40, "Sốt cay": 40, "Hộp giấy": 1}),
        D("Gà rán truyền thống", "Gà rán", 55000, .32, "HIGH", 0, 7, 1.5, -1.4, 0, .05, 0, "ga_ran_truyen_thong", {"Đùi gà": 180, "Bột chiên": 60, "Dầu ăn": 40, "Hộp giấy": 1}),
        D("Gà phô mai", "Gà rán", 65000, .36, "HIGH", 0, 7, .8, -1.2, 0, .05, 0, "ga_phomai", {"Ức gà": 150, "Phô mai": 40, "Bột chiên": 50, "Hộp giấy": 1}),
        D("Combo gà 3 miếng + khoai", "Combo", 89000, .34, "HIGH", 0, 9, 1.0, -1.5, 0, .05, 0, "combo", {"Đùi gà": 420, "Khoai tây": 150, "Bột chiên": 90, "Dầu ăn": 70, "Hộp giấy": 2}),
        D("Khoai tây chiên", "Món phụ", 29000, .30, "MEDIUM", .1, 4, 1.1, -1.5, 0, 0, 0, "phu", {"Khoai tây": 180, "Dầu ăn": 30, "Hộp giấy": 1}),
        D("Pizza cá nhân phô mai", "Pizza", 69000, .33, "MEDIUM", .1, 9, 1.2, -1.2, 0, .1, .05, "pizza", {"Bột pizza": 160, "Phô mai": 90, "Hộp giấy": 1}),
        D("Pizza cá nhân hải sản", "Pizza", 85000, .37, "MEDIUM", .1, 10, .7, -1.1, 0, .1, .05, "pizza", {"Bột pizza": 160, "Phô mai": 70, "Hộp giấy": 1}),
        D("Nước ngọt lon", "Đồ uống", 15000, .5, "LOW", .6, 1, 1.4, -1.8, .15, 0, 0, "drink", {}),
    ],
    "tra": [
        D("Trà sữa trân châu", "Trà sữa", 38000, .30, "MEDIUM", .1, 4, 1.8, -1.8, .15, -.1, 0, "tra_sua", {"Trà": 4, "Sữa": 120, "Trân châu": 60, "Đường": 25, "Ly nắp": 1}),
        D("Trà sữa matcha", "Trà sữa", 45000, .32, "MEDIUM", .1, 4, 1.0, -1.9, .15, -.1, 0, "tra_sua", {"Trà": 5, "Sữa": 140, "Đường": 25, "Ly nắp": 1}),
        D("Trà đào cam sả", "Trà trái cây", 42000, .30, "MEDIUM", .1, 4, 1.7, -2.0, .25, -.15, 0, "tra_trai_cay", {"Trà": 4, "Trái cây": 90, "Đường": 25, "Ly nắp": 1}),
        D("Trà vải", "Trà trái cây", 40000, .30, "MEDIUM", .1, 4, 1.0, -2.0, .25, -.15, 0, "tra_trai_cay", {"Trà": 4, "Trái cây": 80, "Đường": 25, "Ly nắp": 1}),
        D("Hồng trà sữa", "Trà sữa", 32000, .28, "MEDIUM", .1, 4, 1.3, -1.8, .1, -.1, 0, "tra_sua", {"Trà": 4, "Sữa": 120, "Đường": 25, "Ly nắp": 1}),
        D("Sinh tố bơ", "Sinh tố", 45000, .36, "HIGH", 0, 5, .6, -1.7, .2, -.2, 0, "sinh_to", {"Trái cây": 200, "Sữa": 60, "Đường": 20, "Ly nắp": 1}),
        D("Trân châu đường đen", "Trà sữa", 42000, .31, "MEDIUM", .1, 4, 1.2, -1.8, .05, 0, .05, "tra_sua", {"Trà": 4, "Sữa": 140, "Trân châu": 80, "Đường": 30, "Ly nắp": 1}),
        D("Bánh flan", "Món phụ", 15000, .4, "HIGH", 0, 1, .5, -1.4, 0, 0, 0, "phu", {}),
    ],
    "anvat": [
        D("Bánh tráng trộn", "Ăn vặt", 25000, .34, "MEDIUM", .1, 4, 1.8, -1.0, 0, .05, 0, "banh_trang", {"Bánh tráng": 120, "Trứng cút": 4, "Sa tế": 15, "Khô bò": 20}),
        D("Bánh tráng nướng", "Ăn vặt", 22000, .33, "MEDIUM", .1, 4, 1.2, -1.0, 0, .05, 0, "banh_trang", {"Bánh tráng": 80, "Trứng cút": 3, "Sa tế": 10}),
        D("Xiên que mix", "Xiên que", 30000, .38, "HIGH", 0, 5, 1.5, -1.1, 0, .1, .05, "xien", {"Xiên que": 6}),
        D("Xiên bò viên chiên", "Xiên que", 20000, .36, "HIGH", 0, 4, 1.0, -1.1, 0, .1, .05, "xien", {"Xiên que": 4}),
        D("Khoai lắc phô mai", "Ăn vặt", 28000, .32, "MEDIUM", .1, 4, .8, -1.2, 0, 0, 0, "khoai", {}),
        D("Cá viên chiên", "Ăn vặt", 24000, .35, "HIGH", 0, 4, 1.1, -1.1, 0, .1, .05, "xien", {"Xiên que": 5}),
        D("Trà tắc", "Đồ uống", 15000, .3, "LOW", .5, 2, 1.0, -1.8, .25, -.1, 0, "drink", {}),
    ],
    "lau": [
        D("Lẩu Thái hải sản (1 người)", "Lẩu phần", 89000, .38, "HIGH", 0, 12, 1.5, -.6, -.2, .3, .25, "lau_thai", {"Nước lẩu Thái": 400, "Hải sản": 150, "Rau nhúng": 150, "Mì": 80}),
        D("Lẩu Thái bò (1 người)", "Lẩu phần", 95000, .38, "HIGH", 0, 12, 1.3, -.6, -.2, .3, .25, "lau_thai", {"Nước lẩu Thái": 400, "Thịt bò": 120, "Rau nhúng": 150, "Mì": 80}),
        D("Lẩu nấm chay (1 người)", "Lẩu phần", 79000, .34, "HIGH", 0, 11, .5, -.7, -.2, .25, .2, "lau_nam", {"Nước lẩu Thái": 350, "Rau nhúng": 200, "Mì": 80}),
        D("Thêm bò", "Món thêm", 35000, .4, "HIGH", 0, 2, .8, -1.0, 0, .05, 0, "them", {"Thịt bò": 80}),
        D("Thêm hải sản", "Món thêm", 40000, .42, "HIGH", 0, 2, .6, -1.0, 0, .05, 0, "them", {"Hải sản": 90}),
    ],
    "chay": [
        D("Cơm chay thập cẩm", "Cơm chay", 40000, .33, "MEDIUM", .1, 5, 1.6, -.8, 0, 0, 0, "com_chay", {"Đậu hũ": 80, "Nấm": 50, "Gạo": 200, "Rau củ": 80}),
        D("Cơm chay đậu hũ sả ớt", "Cơm chay", 38000, .32, "MEDIUM", .1, 5, 1.1, -.8, 0, 0, 0, "com_chay", {"Đậu hũ": 120, "Gạo": 200, "Rau củ": 50}),
        D("Bún chay", "Bún chay", 38000, .33, "HIGH", 0, 5, 1.0, -.7, -.1, .15, .1, "bun_chay", {"Bún tươi": 200, "Đậu hũ": 60, "Nấm": 40}),
        D("Nấm xào chay", "Món chay", 45000, .38, "MEDIUM", .1, 5, .7, -.9, 0, 0, 0, "mon_chay", {"Nấm": 160, "Rau củ": 60}),
        D("Chè dưỡng nhan", "Tráng miệng", 18000, .35, "MEDIUM", .1, 2, .6, -1.3, .15, 0, 0, "phu", {}),
    ],
    "banhmi": [
        D("Bánh mì thịt nguội", "Bánh mì", 25000, .36, "HIGH", 0, 3, 1.8, -1.0, 0, 0, 0, "bm", {"Bánh mì": 1, "Pate": 20, "Thịt nguội": 40, "Rau dưa": 30}),
        D("Bánh mì ốp la", "Bánh mì", 22000, .34, "HIGH", 0, 3, 1.3, -1.0, 0, 0, 0, "bm", {"Bánh mì": 1, "Trứng": 2, "Rau dưa": 20}),
        D("Bánh mì chả", "Bánh mì", 23000, .35, "HIGH", 0, 3, .9, -1.0, 0, 0, 0, "bm", {"Bánh mì": 1, "Pate": 15, "Thịt nguội": 30}),
        D("Xôi mặn", "Xôi", 28000, .34, "HIGH", 0, 3, 1.4, -.9, 0, .05, .05, "xoi", {"Gạo nếp": 150, "Thịt nguội": 30}),
        D("Xôi gà", "Xôi", 32000, .35, "HIGH", 0, 3, .8, -.9, 0, .05, .05, "xoi", {"Gạo nếp": 150, "Thịt nguội": 50}),
    ],
}
# Nhóm voucher/khuyến mãi lịch sử không nằm ở đây (engine.py)
