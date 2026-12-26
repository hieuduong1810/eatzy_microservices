"""Thời tiết thật theo giờ từ Open-Meteo (archive). Nguồn: Open-Meteo.com, CC BY 4.0.

Open-Meteo có thể sửa lại số liệu cũ, và chỉ cần một giờ mưa khác đi là số đơn đã khác. Muốn sinh lại đúng một bộ dữ liệu,
đặt tệp thời tiết của lần chạy đó vào thư mục weather/ (tệp weather_<từ>_<đến>.json trong bộ nhớ đệm); ngày nào thiếu mới tải thêm."""
import json, os
from datetime import date, timedelta
from pathlib import Path

import requests
from . import config

URL = "https://archive-api.open-meteo.com/v1/archive"
SAVED = Path(__file__).resolve().parent.parent / "weather"


def _parse(data):
    out = {}
    for i, t in enumerate(data["time"]):
        d, h = date.fromisoformat(t[:10]), int(t[11:13])
        out[(d, h)] = dict(temp=data["temperature_2m"][i], app=data["apparent_temperature"][i],
                           rain=data["precipitation"][i] or 0.0, rh=data["relative_humidity_2m"][i], code=data["weather_code"][i])
    return out


def _download(start: date, end: date):
    os.makedirs(config.CACHE_DIR, exist_ok=True)
    path = os.path.join(config.CACHE_DIR, f"weather_{start}_{end}.json")
    if os.path.exists(path):
        return json.load(open(path))
    r = requests.get(URL, params=dict(latitude=config.LAT0, longitude=config.LON0, start_date=str(start), end_date=str(end),
                                      hourly="temperature_2m,apparent_temperature,precipitation,relative_humidity_2m,weather_code",
                                      timezone="Asia/Bangkok"), timeout=60)
    r.raise_for_status()
    data = r.json()["hourly"]
    json.dump(data, open(path, "w"))
    return data


def load(start: date, end: date):
    out = {}
    for p in sorted(SAVED.glob("weather_*.json")):
        out.update(_parse(json.load(open(p))))
    missing = [d for d in (start + timedelta(days=i) for i in range((end - start).days + 1)) if (d, 23) not in out]
    if missing:
        out = {**_parse(_download(missing[0], missing[-1])), **out}
    return out
