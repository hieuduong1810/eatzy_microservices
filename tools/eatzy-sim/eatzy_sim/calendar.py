"""Lịch: lễ, lương, mùa thi, rằm / mùng 1 (xấp xỉ), ngày đặc biệt của trà sữa."""
from datetime import date

HOLIDAYS = {date(2026, 9, 1): "Nghỉ lễ Quốc khánh", date(2026, 9, 2): "Quốc khánh", date(2026, 10, 20): "Ngày Phụ nữ Việt Nam",
            date(2026, 11, 20): "Ngày Nhà giáo Việt Nam", date(2026, 12, 24): "Giáng sinh (đêm)", date(2026, 12, 25): "Giáng sinh"}
SHOPPING = {date(2026, 11, 11): "11/11", date(2026, 12, 12): "12/12"}
# Ngày mùng 1 và rằm âm lịch xấp xỉ (sai số ±1 ngày), ghi rõ là ước lượng.
LUNAR_FIRST = [date(2026, 9, 11), date(2026, 10, 10), date(2026, 11, 9), date(2026, 12, 9)]
LUNAR_FULL = [date(2026, 9, 26), date(2026, 10, 26), date(2026, 11, 24), date(2026, 12, 24)]
EXAM_WEEKS = [(date(2026, 10, 26), date(2026, 11, 1)), (date(2026, 12, 1), date(2026, 12, 7))]


def is_exam(d: date) -> bool:
    return any(a <= d <= b for a, b in EXAM_WEEKS)


def is_vegan_day(d: date) -> bool:
    return d in LUNAR_FIRST or d in LUNAR_FULL


def calendar_factor(d: date, rtype: str) -> float:
    f = 1.0
    if d in HOLIDAYS:
        f *= {"com": 0.7, "lau": 1.2, "ga": 1.1}.get(rtype, 1.0)
    if d in (date(2026, 10, 20), date(2026, 11, 20)) and rtype in ("tra", "anvat"):
        f *= 1.3
    if d in SHOPPING:
        f *= 1.15 if rtype in ("ga", "tra") else 1.0
    if 1 <= d.day <= 5:
        f *= 1.06  # đầu tháng có lương / tiền nhà gửi
    if is_exam(d) and rtype in ("anvat", "tra"):
        f *= 1.12
    if rtype == "chay":
        f *= 2.4 if is_vegan_day(d) else 0.85
    return f
