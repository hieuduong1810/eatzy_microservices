"""Thời tiết thật theo giờ từ Open-Meteo (archive). Có cache; nguồn: Open-Meteo.com, CC BY 4.0."""
import json, os
from datetime import date, timedelta
import requests
from . import config

URL = "https://archive-api.open-meteo.com/v1/archive"


def load(start: date, end: date):
    os.makedirs(config.CACHE_DIR, exist_ok=True)
    path = os.path.join(config.CACHE_DIR, f"weather_{start}_{end}.json")
    if os.path.exists(path):
        data = json.load(open(path))
    else:
        r = requests.get(URL, params=dict(latitude=config.LAT0, longitude=config.LON0, start_date=str(start), end_date=str(end),
                                          hourly="temperature_2m,apparent_temperature,precipitation,relative_humidity_2m,weather_code",
                                          timezone="Asia/Bangkok"), timeout=60)
        r.raise_for_status()
        data = r.json()["hourly"]
        json.dump(data, open(path, "w"))
    out = {}
    for i, t in enumerate(data["time"]):
        d, h = date.fromisoformat(t[:10]), int(t[11:13])
        out[(d, h)] = dict(temp=data["temperature_2m"][i], app=data["apparent_temperature"][i],
                           rain=data["precipitation"][i] or 0.0, rh=data["relative_humidity_2m"][i], code=data["weather_code"][i])
    return out
