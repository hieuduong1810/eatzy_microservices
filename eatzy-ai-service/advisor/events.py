"""Sự kiện công khai (docs/ai-advisor/16, mục 2): lịch bóng đá đọc từ eatzy_ai_db.event.
Với dữ liệu mô phỏng, lịch này do bộ mô phỏng nạp (source=SIMULATED, lịch tự đặt, không phải lịch thật);
mức tăng đơn thật của từng trận là đáp án ẩn và AI không đọc."""
from datetime import date, timedelta

from . import config, db

_cache: dict | None = None


def _load() -> dict:
    """{ngày địa phương: [(giờ đá, độ lớn)]}. Bảng chưa có hoặc rỗng thì trả về {} (mô hình chạy như không có sự kiện)."""
    global _cache
    if _cache is None:
        try:
            df = db.q(f"select start_at, importance from {config.AI_SCHEMA}.event where type='FOOTBALL'")
        except Exception:
            return {}
        out: dict = {}
        for ts, imp in zip(df["start_at"], df["importance"]):
            local = ts + timedelta(hours=7)  # lưu UTC
            out.setdefault(local.date(), []).append((local.hour + local.minute / 60.0, int(imp)))
        _cache = out
    return _cache


def reset_cache():
    global _cache
    _cache = None


def match_importance(d: date) -> int:
    """Độ lớn lớn nhất của trận đá trong ngày d (0 nếu không có trận)."""
    return max((imp for _, imp in _load().get(d, ())), default=0)
