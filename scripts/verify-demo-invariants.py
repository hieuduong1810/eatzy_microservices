"""Read-only SQL acceptance assertions for the named demo/load projects, never the owner DB."""
import argparse, json, pathlib, subprocess, datetime
ROOT=pathlib.Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('--project',choices=['eatzy-demo','eatzy-load'],default='eatzy-demo');args=parser.parse_args()
if args.project=='eatzy-demo':
    compose=['docker','compose','--env-file','.env.demo','-p',args.project,'-f','docker-compose.yml','-f','docker-compose.demo.yml']
    initial_stock=200
else:
    compose=['docker','compose','-p',args.project,'-f',str(ROOT/'build/review/eatzy-load/compose.json')]
    initial_stock=100000
def sql(query):
    result=subprocess.run(compose+['exec','-T','demo-db','sh','-c','MYSQL_PWD="$MARIADB_ROOT_PASSWORD" mariadb -uroot -N -r'],
            input=query.encode(),cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
    if result.returncode:raise RuntimeError('Scoped read-only SQL verification failed; query output not printed')
    return result.stdout.decode().strip()
assert sql("SELECT config_value FROM eatzy_system_config_db.system_configuration WHERE config_key='DEMO_DATASET_VERSION';")=='20261126-v1'
if args.project=='eatzy-load':assert sql("SELECT config_value FROM eatzy_system_config_db.system_configuration WHERE config_key='DEMO_LOAD_FIXTURE_VERSION';")=='1'
checks={
 'wallet_ledger_mismatch':"SELECT COUNT(*) FROM eatzy_payment_db.wallets w LEFT JOIN (SELECT wallet_id,SUM(amount) amount FROM eatzy_payment_db.wallet_transactions GROUP BY wallet_id) l ON l.wallet_id=w.id WHERE w.balance<>COALESCE(l.amount,0)",
 'negative_wallets':"SELECT COUNT(*) FROM eatzy_payment_db.wallets WHERE balance<0",
 'unbalanced_order_ledger':"SELECT COUNT(*) FROM (SELECT order_id FROM eatzy_payment_db.wallet_transactions WHERE order_id IS NOT NULL GROUP BY order_id HAVING SUM(amount)<>0) x",
 'negative_stock':"SELECT COUNT(*) FROM eatzy_restaurant_db.dishes WHERE availability_quantity<0",
 'stock_conservation_mismatch':f"SELECT ABS({initial_stock}-(SELECT availability_quantity FROM eatzy_restaurant_db.dishes WHERE id=1)-COALESCE((SELECT SUM(i.quantity) FROM eatzy_restaurant_db.stock_reservation_items i JOIN eatzy_restaurant_db.stock_reservations r ON r.order_id=i.order_id WHERE i.dish_id=1 AND r.state IN ('RESERVED','CONSUMED')),0))",
 'pending_order_workflows':"SELECT COUNT(*) FROM eatzy_order_db.orders WHERE workflow_status NOT IN ('COMPLETED','CANCELLED') OR workflow_status IS NULL",
 'pending_saga_commands':"SELECT COUNT(*) FROM eatzy_order_db.order_operations WHERE state NOT IN ('COMPLETED','SUPERSEDED','FAILED')",
 'delivered_without_settlement':"SELECT COUNT(*) FROM eatzy_order_db.orders WHERE order_status='DELIVERED' AND (workflow_status<>'COMPLETED' OR payment_status<>'PAID')",
 'delivered_without_earnings':"SELECT COUNT(*) FROM eatzy_order_db.orders o LEFT JOIN eatzy_order_db.order_earnings_summary e ON e.order_id=o.id WHERE o.order_status='DELIVERED' AND e.id IS NULL",
 'duplicate_earnings':"SELECT COUNT(*) FROM (SELECT order_id FROM eatzy_order_db.order_earnings_summary GROUP BY order_id HAVING COUNT(*)<>1) x",
 'earnings_money_mismatch':"SELECT COUNT(*) FROM eatzy_order_db.order_earnings_summary e JOIN eatzy_order_db.orders o ON o.id=e.order_id WHERE e.driver_net_earning+e.restaurant_net_earning+e.platform_total_earning<>o.total_amount",
 'trip_counter_mismatch':"SELECT COUNT(*) FROM eatzy_auth_db.driver_profiles p LEFT JOIN (SELECT driver_user_id,COUNT(*) trips FROM eatzy_auth_db.driver_completed_trips GROUP BY driver_user_id) t ON t.driver_user_id=p.user_id WHERE COALESCE(p.completed_trips,0)<>COALESCE(t.trips,0)",
 'wrong_trip_owner':"SELECT COUNT(*) FROM eatzy_auth_db.driver_completed_trips t JOIN eatzy_order_db.orders o ON o.id=t.order_id WHERE t.driver_user_id<>o.driver_id OR o.order_status<>'DELIVERED'",
 'leaked_driver_reservation':"SELECT COUNT(*) FROM eatzy_auth_db.driver_profiles WHERE reserved_order_id IS NOT NULL",
 'cancelled_stock_not_released':"SELECT COUNT(*) FROM eatzy_order_db.orders o JOIN eatzy_restaurant_db.stock_reservations r ON r.order_id=o.id WHERE o.workflow_status='CANCELLED' AND r.state NOT IN ('RELEASED','REJECTED')",
 'wrong_restaurant_earning_owner':"SELECT COUNT(*) FROM eatzy_payment_db.wallet_transactions t JOIN eatzy_payment_db.wallets w ON w.id=t.wallet_id JOIN eatzy_order_db.orders o ON o.id=t.order_id WHERE t.transaction_type='RESTAURANT_EARNING' AND w.user_id<>o.restaurant_owner_id",
 'wrong_driver_earning_owner':"SELECT COUNT(*) FROM eatzy_payment_db.wallet_transactions t JOIN eatzy_payment_db.wallets w ON w.id=t.wallet_id JOIN eatzy_order_db.orders o ON o.id=t.order_id WHERE t.transaction_type='DELIVERY_EARNING' AND w.user_id<>o.driver_id",
 'wallet_payment_or_refund_mismatch':"SELECT COUNT(*) FROM eatzy_order_db.orders o WHERE o.payment_method='WALLET' AND COALESCE((SELECT SUM(t.amount) FROM eatzy_payment_db.wallet_transactions t JOIN eatzy_payment_db.wallets w ON w.id=t.wallet_id WHERE t.order_id=o.id AND w.user_id=o.customer_id),0)<>CASE WHEN o.workflow_status='COMPLETED' THEN -o.total_amount ELSE 0 END",
 'cod_customer_wallet_was_charged':"SELECT COUNT(*) FROM eatzy_order_db.orders o WHERE o.payment_method='COD' AND COALESCE((SELECT SUM(t.amount) FROM eatzy_payment_db.wallet_transactions t JOIN eatzy_payment_db.wallets w ON w.id=t.wallet_id WHERE t.order_id=o.id AND w.user_id=o.customer_id),0)<>0",
 'driver_net_money_mismatch':"SELECT COUNT(*) FROM eatzy_order_db.orders o WHERE o.driver_id IS NOT NULL AND COALESCE((SELECT SUM(t.amount) FROM eatzy_payment_db.wallet_transactions t JOIN eatzy_payment_db.wallets w ON w.id=t.wallet_id WHERE t.order_id=o.id AND w.user_id=o.driver_id),0)<>CASE WHEN o.workflow_status='COMPLETED' THEN o.driver_earning_snapshot-CASE WHEN o.payment_method='COD' THEN o.total_amount ELSE 0 END ELSE 0 END",
 'restaurant_net_money_mismatch':"SELECT COUNT(*) FROM eatzy_order_db.orders o WHERE COALESCE((SELECT SUM(t.amount) FROM eatzy_payment_db.wallet_transactions t JOIN eatzy_payment_db.wallets w ON w.id=t.wallet_id WHERE t.order_id=o.id AND w.user_id=o.restaurant_owner_id),0)<>CASE WHEN o.workflow_status='COMPLETED' THEN o.restaurant_earning_snapshot ELSE 0 END",
 'treasury_net_money_mismatch':"SELECT COUNT(*) FROM eatzy_order_db.orders o LEFT JOIN eatzy_order_db.order_earnings_summary e ON e.order_id=o.id WHERE COALESCE((SELECT SUM(t.amount) FROM eatzy_payment_db.wallet_transactions t JOIN eatzy_payment_db.wallets w ON w.id=t.wallet_id WHERE t.order_id=o.id AND w.user_id=16),0)<>CASE WHEN o.workflow_status='COMPLETED' THEN e.platform_total_earning ELSE 0 END",
 'orphan_trip_records':"SELECT COUNT(*) FROM eatzy_auth_db.driver_completed_trips t LEFT JOIN eatzy_order_db.orders o ON o.id=t.order_id WHERE o.id IS NULL",
 'orphan_stock_reservations':"SELECT COUNT(*) FROM eatzy_restaurant_db.stock_reservations r LEFT JOIN eatzy_order_db.orders o ON o.id=r.order_id WHERE o.id IS NULL",
 'duplicate_earning_ledger':"SELECT COUNT(*) FROM (SELECT order_id,wallet_id,transaction_type FROM eatzy_payment_db.wallet_transactions WHERE transaction_type IN ('RESTAURANT_EARNING','DELIVERY_EARNING') GROUP BY order_id,wallet_id,transaction_type HAVING COUNT(*)>1) x",
}
results={name:int(sql(query+';')) for name,query in checks.items()}
counts=sql('SELECT order_status,COUNT(*) FROM eatzy_order_db.orders GROUP BY order_status ORDER BY order_status;')
proof={'project':args.project,'capturedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'readOnly':True,
       'initialDish1Stock':initial_stock,'violations':results,'orderCounts':counts,'passed':all(n==0 for n in results.values())}
target=ROOT/'build/review'/('invariants-'+args.project+'-20261127.json');target.write_text(json.dumps(proof,indent=2))
print(json.dumps(proof));raise SystemExit(0 if proof['passed'] else 1)
