import argparse, time
from datetime import date, timedelta

from . import config, db, load, weather
from .engine import Sim


def main():
    ap = argparse.ArgumentParser(prog="sim")
    ap.add_argument("cmd", choices=["backfill", "reset"])
    ap.add_argument("--from", dest="start", default=config.START)
    ap.add_argument("--to", dest="end", default=None)
    ap.add_argument("--confirm", action="store_true")
    a = ap.parse_args()
    conn = db.connect()
    if a.cmd == "reset":
        if not a.confirm:
            raise SystemExit("Thêm --confirm để xóa dữ liệu mô phỏng")
        load.reset(conn)
        print("đã xóa")
        return
    start = date.fromisoformat(a.start)
    end = date.fromisoformat(a.end) if a.end else date.today() - timedelta(days=1)
    t0 = time.time()
    print(f"thời tiết {start} -> {end}")
    wx = weather.load(start, end)
    load.reset(conn)
    load.ddl_aux(conn)
    sim = Sim()
    ids = load.seed_world(conn, sim)
    load.seed_demo_base(conn, sim, ids)
    print("sinh dữ liệu ...")
    o = sim.run(start, end, wx)
    print(f"đơn={len(o['orders'])} món={len(o['items'])} review={len(o['reviews'])} kho={len(o['stock_tx'])}  ({time.time()-t0:.0f}s)")
    load.load_results(conn, sim, o, ids)
    print(f"xong trong {time.time()-t0:.0f}s")


if __name__ == "__main__":
    main()
