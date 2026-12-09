"""Thời tiết: lịch sử (Open-Meteo archive) và dự báo (Open-Meteo forecast). Nguồn: Open-Meteo.com, CC BY 4.0."""
import json
import os
from datetime import date, timedelta

import pandas as pd
import requests

from . import config

H = "temperature_2m,apparent_temperature,precipitation"


def _cached(name, fn):
    os.makedirs(config.CACHE_DIR, exist_ok=True)
    p = os.path.join(config.CACHE_DIR, name)
    if os.path.exists(p):
        return json.load(open(p))
    data = fn()
    json.dump(data, open(p, "w"))
    return data


def _frame(h):
    df = pd.DataFrame(h)
    df["day"] = pd.to_datetime(df["time"]).dt.date
    df["hour"] = pd.to_datetime(df["time"]).dt.hour
    return df.rename(columns={"temperature_2m": "temp", "apparent_temperature": "app", "precipitation": "rain"})


def history(a: date, b: date) -> pd.DataFrame:
    def go():
        r = requests.get("https://archive-api.open-meteo.com/v1/archive", params=dict(latitude=config.LAT, longitude=config.LON, start_date=str(a), end_date=str(b),
                                                                                         hourly=H, timezone="Asia/Bangkok"), timeout=60)
        r.raise_for_status()
        return r.json()["hourly"]
    return _frame(_cached(f"hist_{a}_{b}.json", go))


def forecast(days: int = 7) -> pd.DataFrame:
    """Dự báo từ hôm nay. Không cache qua ngày: key theo ngày."""
    today = date.fromisoformat(config.TODAY) if config.TODAY else date.today()
    end = today + timedelta(days=days)
    try:
        def go():
            r = requests.get("https://api.open-meteo.com/v1/forecast", params=dict(latitude=config.LAT, longitude=config.LON, hourly=H, timezone="Asia/Bangkok",
                                                                                     start_date=str(today), end_date=str(end)), timeout=30)
            r.raise_for_status()
            return r.json()["hourly"]
        return _frame(_cached(f"fc_{today}_{end}.json", go))
    except Exception:
        return pd.DataFrame(columns=["day", "hour", "temp", "app", "rain"])


def daily(df: pd.DataFrame) -> pd.DataFrame:
    if df.empty:
        return pd.DataFrame(columns=["day", "rain_mm", "rain_hours", "tmax", "app_max", "tmean"])
    g = df.groupby("day")
    out = pd.DataFrame(dict(rain_mm=g["rain"].sum(), rain_hours=g["rain"].apply(lambda s: int((s > 0.5).sum())), tmax=g["temp"].max(),
                            app_max=g["app"].max(), tmean=g["temp"].mean())).reset_index()
    return out
