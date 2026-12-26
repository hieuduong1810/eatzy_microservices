import os

DB_URL = os.getenv("ADVISOR_DB_URL", "mysql+pymysql://root:123456@host.docker.internal:3307/?charset=utf8mb4")
JWKS_URI = os.getenv("AUTH_JWKS_URI", "http://host.docker.internal:8081/.well-known/jwks.json")
LAT, LON = float(os.getenv("WEATHER_LAT", "10.87")), float(os.getenv("WEATHER_LON", "106.80"))
TZ_OFFSET = 7
CACHE_DIR = os.getenv("ADVISOR_CACHE", "/tmp/advisor-cache")
GEMINI_KEY = os.getenv("GOOGLE_API_KEY") or os.getenv("GEMINI_API_KEY")
GEMINI_MODEL = os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite")
# Thời điểm "hôm nay" của hệ thống: mặc định ngày thật; đặt ADVISOR_TODAY=2026-12-09 để cố định khi demo/đánh giá.
TODAY = os.getenv("ADVISOR_TODAY")
AI_SCHEMA = "eatzy_ai_db"
