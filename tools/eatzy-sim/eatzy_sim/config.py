"""Tham số toàn cục của bộ mô phỏng (docs/ai-advisor/03). Đổi ở đây hoặc qua biến môi trường."""
import os

START = os.getenv("SIM_START", "2026-09-01")
SEED = int(os.getenv("SIM_SEED", "2026"))
N_CUSTOMERS = int(os.getenv("SIM_CUSTOMERS", "2000"))
N_DRIVERS = int(os.getenv("SIM_DRIVERS", "60"))
SCALE = float(os.getenv("SIM_SCALE", "1.0"))  # nhân số đơn nền của mọi quán
LAT0, LON0 = 10.8700, 106.8000  # làng đại học, TP. Thủ Đức
TZ_OFFSET_H = 7

DB = dict(
    host=os.getenv("DB_HOST", "host.docker.internal"),
    port=int(os.getenv("DB_PORT", "3307")),
    user=os.getenv("DB_USER", "root"),
    password=os.getenv("DB_PASSWORD", "123456"),
    charset="utf8mb4",
    autocommit=False,
)
DEMO_PASSWORD = os.getenv("SIM_DEMO_PASSWORD", "Eatzy@2026")
CACHE_DIR = os.getenv("SIM_CACHE", "/cache")
