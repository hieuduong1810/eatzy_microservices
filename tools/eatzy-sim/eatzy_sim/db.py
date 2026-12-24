"""Kết nối MariaDB, đọc cấu trúc bảng từ information_schema và ghi theo lô."""
import pymysql
from . import config


def connect(db=None):
    return pymysql.connect(database=db, **config.DB)


_cols_cache = {}


def columns(conn, schema, table):
    key = (schema, table)
    if key not in _cols_cache:
        with conn.cursor() as c:
            c.execute("select column_name from information_schema.columns where table_schema=%s and table_name=%s", key)
            _cols_cache[key] = {r[0] for r in c.fetchall()}
    return _cols_cache[key]


def insert(conn, schema, table, rows, chunk=4000):
    """Ghi list[dict]; chỉ giữ các cột có thật trong bảng (tên cột Hibernate đọc từ information_schema)."""
    if not rows:
        return 0
    cols = columns(conn, schema, table)
    if not cols:
        raise RuntimeError(f"Không thấy bảng {schema}.{table}: hãy chạy service tương ứng một lần để Hibernate tạo bảng")
    if "version" in cols and "version" not in rows[0]:  # khóa lạc quan của Hibernate (@Version): để trống thì ứng dụng không cập nhật được dòng này
        for r in rows:
            r["version"] = 0
    keys = [k for k in rows[0].keys() if k in cols]
    missing = [k for k in rows[0].keys() if k not in cols]
    if missing:
        raise RuntimeError(f"{schema}.{table} thiếu cột {missing}; cột hiện có: {sorted(cols)}")
    sql = f"insert into `{schema}`.`{table}` ({','.join('`'+k+'`' for k in keys)}) values ({','.join(['%s']*len(keys))})"
    with conn.cursor() as c:
        for i in range(0, len(rows), chunk):
            c.executemany(sql, [tuple(r[k] for k in keys) for r in rows[i:i + chunk]])
    conn.commit()
    return len(rows)


def run(conn, sql, args=None):
    with conn.cursor() as c:
        c.execute(sql, args)
        out = c.fetchall()
    conn.commit()
    return out


def truncate(conn, schema, tables):
    with conn.cursor() as c:
        c.execute("set foreign_key_checks=0")
        for t in tables:
            if columns(conn, schema, t):
                c.execute(f"truncate table `{schema}`.`{t}`")
        c.execute("set foreign_key_checks=1")
    conn.commit()
