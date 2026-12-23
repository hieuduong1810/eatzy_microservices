"""Read-only MariaDB plans for the isolated load dataset; run after the load drains."""
import datetime
import json
import pathlib
import re
import subprocess

ROOT = pathlib.Path(__file__).resolve().parents[1]
COMPOSE = ROOT / 'build/review/eatzy-load/compose.json'


def sql(query):
    result = subprocess.run(
        ['docker', 'compose', '-p', 'eatzy-load', '-f', str(COMPOSE), 'exec', '-T',
         'demo-db', 'sh', '-c',
         'MYSQL_PWD="$MARIADB_ROOT_PASSWORD" mariadb -uroot -N -r eatzy_order_db'],
        input=query.encode(), cwd=ROOT, capture_output=True, timeout=30)
    if result.returncode:
        raise RuntimeError('Scoped query-plan collection failed; diagnostics suppressed')
    return result.stdout.decode().strip()


assert sql("SELECT config_value FROM eatzy_system_config_db.system_configuration "
           "WHERE config_key='DEMO_LOAD_FIXTURE_VERSION'") == '1'
pending = int(sql("SELECT COUNT(*) FROM orders WHERE workflow_status IS NULL "
                  "OR workflow_status NOT IN ('COMPLETED','CANCELLED')"))
if pending:
    raise RuntimeError('Drain pending orders before collecting query plans')

# Pick actual synthetic participants, not guessed IDs. No customer data is exported.
customer, driver, restaurant = map(int, sql(
    'SELECT MIN(customer_id),MIN(driver_id),MIN(restaurant_id) FROM orders').split('\t'))
request_key_hex = sql(f'SELECT HEX(request_key) FROM orders WHERE customer_id={customer} '
                      'AND request_key IS NOT NULL ORDER BY id LIMIT 1')
if not re.fullmatch(r'[0-9A-F]{32,800}', request_key_hex):
    raise RuntimeError('No representative synthetic idempotency key found')
request_key = bytes.fromhex(request_key_hex).decode('ascii')
if not re.fullmatch(r'[A-Za-z0-9_-]{16,100}', request_key):
    raise RuntimeError('Unexpected synthetic idempotency key format')
queries = {
    'customer_history': f'SELECT * FROM orders WHERE customer_id={customer} '
                        'ORDER BY created_at DESC,id DESC LIMIT 50',
    'restaurant_live': f'SELECT * FROM orders WHERE restaurant_id={restaurant} '
                       "AND order_status IN ('PENDING','PREPARING','DRIVER_ASSIGNED') LIMIT 100",
    'driver_active': f'SELECT * FROM orders WHERE driver_id={driver} '
                     "AND order_status IN ('DRIVER_ASSIGNED','READY','PICKED_UP','ARRIVED') LIMIT 1",
    'idempotency': f'SELECT id FROM orders WHERE customer_id={customer} '
                   f"AND request_key='{request_key}'",
    'settled_gmv': 'SELECT COUNT(*),COALESCE(SUM(total_amount),0) FROM orders '
                   "WHERE order_status='DELIVERED' AND workflow_status='COMPLETED' AND payment_status='PAID'",
}
plans = {}
for name, query in queries.items():
    # The client's raw mode preserves the JSON document for normal parsing.
    raw = sql('EXPLAIN FORMAT=JSON ' + query)
    plans[name] = json.loads(raw)
proof = {
    'capturedAt': datetime.datetime.now(datetime.timezone.utc).isoformat(),
    'scope': 'Read-only isolated eatzy-load; actual current dataset, no forced indexes',
    'orderCount': int(sql('SELECT COUNT(*) FROM orders')),
    'plans': plans,
    'limitation': 'Plans describe these bounded query shapes, not end-to-end latency or every generated ORM statement.',
}
target = ROOT / 'performance/results/demo-load-query-plans.json'
target.parent.mkdir(parents=True, exist_ok=True)
target.write_text(json.dumps(proof, indent=2), encoding='utf-8')
print('Collected five query plans on', proof['orderCount'], 'orders; no owner database accessed.')
