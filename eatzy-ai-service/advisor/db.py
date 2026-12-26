from functools import lru_cache

import pandas as pd
from sqlalchemy import create_engine, text

from . import config


@lru_cache(maxsize=1)
def engine():
    return create_engine(config.DB_URL, pool_pre_ping=True, pool_size=5, pool_recycle=1800)


def q(sql: str, **params) -> pd.DataFrame:
    with engine().connect() as c:
        return pd.read_sql(text(sql), c, params=params)


def run(sql: str, **params):
    with engine().begin() as c:
        c.execute(text(sql), params)


def ensure_ai_schema():
    """Bảng riêng của Advisor trong eatzy_ai_db (nguồn đã có sẵn: browse_hourly, dish_stock_snapshot, dish_stock_event)."""
    run(f"create database if not exists {config.AI_SCHEMA} character set utf8mb4")
    run(f"""create table if not exists {config.AI_SCHEMA}.advisor_report (
        id bigint auto_increment primary key, restaurant_id bigint, kind varchar(32), as_of date, created_at datetime, payload longtext,
        key ix_rep (restaurant_id, kind, as_of))""")
    run(f"""create table if not exists {config.AI_SCHEMA}.action_audit (
        id bigint auto_increment primary key, restaurant_id bigint, action_key varchar(120), category varchar(32), title varchar(255),
        payload longtext, status varchar(16), created_at datetime, decided_at datetime null, decided_by bigint null, note text null,
        key ix_act (restaurant_id, status))""")
    run(f"""create table if not exists {config.AI_SCHEMA}.model_metric (
        id bigint auto_increment primary key, restaurant_id bigint, model varchar(40), metric varchar(40), value double, baseline double null,
        n int, created_at datetime, key ix_mm (restaurant_id, model))""")
