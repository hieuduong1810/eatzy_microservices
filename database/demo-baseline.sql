-- DEMO COPY ONLY. Invoked by init-demo.sh in a new eatzy-demo DB volume.
-- Keep the original snapshot unchanged; remove historical transactions only from this copy.
-- Refuse accidental standalone execution, and refuse resetting an already initialized demo.
SET @demo_guard = IF(COALESCE(@eatzy_demo_bootstrap, '') = 'eatzy-demo-v1', 'SELECT 1', 'REFUSE_UNSCOPED_DEMO_RESET');
PREPARE demo_guard FROM @demo_guard;
EXECUTE demo_guard;
DEALLOCATE PREPARE demo_guard;
SET @demo_guard = IF((SELECT COUNT(*) FROM eatzy_system_config_db.system_configuration WHERE config_key='DEMO_DATASET_VERSION')=0, 'SELECT 1', 'REFUSE_EXISTING_DEMO_RESET');
PREPARE demo_guard FROM @demo_guard;
EXECUTE demo_guard;
DEALLOCATE PREPARE demo_guard;

START TRANSACTION;
DELETE FROM eatzy_cart_db.cart_item_options;
DELETE FROM eatzy_cart_db.cart_items;
DELETE FROM eatzy_cart_db.carts;
DELETE FROM eatzy_cart_db.event_outbox;
DELETE FROM eatzy_order_db.order_item_options;
DELETE FROM eatzy_order_db.order_items;
DELETE FROM eatzy_order_db.voucher_order;
DELETE FROM eatzy_order_db.order_earnings_summary;
DELETE FROM eatzy_order_db.order_operations;
DELETE FROM eatzy_order_db.order_outbox;
DELETE FROM eatzy_order_db.orders;
DELETE FROM eatzy_payment_db.voucher_reservations;
DELETE FROM eatzy_payment_db.payment_operations;
DELETE FROM eatzy_payment_db.payment_settlement_review;
DELETE FROM eatzy_payment_db.order_payments;
DELETE FROM eatzy_payment_db.wallet_transactions;
DELETE FROM eatzy_auth_db.driver_reservations;
DELETE FROM eatzy_auth_db.driver_completed_trips;
DELETE FROM eatzy_auth_db.driver_geo_projections;
DELETE FROM eatzy_auth_db.event_outbox;
DELETE FROM eatzy_auth_db.otp_deliveries;
DELETE FROM eatzy_auth_db.email_verifications;
DELETE FROM eatzy_communication_db.chat_messages;
DELETE FROM eatzy_interaction_db.reviews;
DELETE FROM eatzy_interaction_db.scoring_inbox;
DELETE FROM eatzy_interaction_db.user_restaurant_scores;
DELETE FROM eatzy_interaction_db.user_type_scores;
DELETE FROM eatzy_interaction_db.event_outbox;
DELETE FROM eatzy_restaurant_db.stock_reservation_items;
DELETE FROM eatzy_restaurant_db.stock_reservations;
DELETE FROM eatzy_restaurant_db.event_outbox;
DELETE FROM eatzy_restaurant_db.reviews;

UPDATE eatzy_auth_db.users SET refresh_token=NULL,session_id=NULL;
INSERT INTO eatzy_auth_db.addresses(customer_id,label,address_line,latitude,longitude)
SELECT 18,'DEMO - Thu Duc','Diem giao hang DEMO gan cum nha hang Thu Duc',10.883,106.7815
WHERE NOT EXISTS (SELECT 1 FROM eatzy_auth_db.addresses WHERE customer_id=18 AND label='DEMO - Thu Duc');
UPDATE eatzy_auth_db.driver_profiles SET status='OFFLINE',reserved_order_id=NULL,completed_trips=0,average_rating=0;
-- The primary driver has complete test documents; extend their DEMO validity at import time.
UPDATE eatzy_auth_db.driver_profiles SET driver_license_expiry=DATE_ADD(CURDATE(),INTERVAL 5 YEAR),
    vehicle_insurance_expiry=DATE_ADD(CURDATE(),INTERVAL 2 YEAR) WHERE user_id=17;
-- Other seeded drivers intentionally require documents: do not label incomplete KYC as approved.
UPDATE eatzy_auth_db.driver_profiles SET national_id_status=0 WHERE user_id<>17;
UPDATE eatzy_restaurant_db.restaurants SET average_rating=0,one_star_count=0,two_star_count=0,
    three_star_count=0,four_star_count=0,five_star_count=0;
UPDATE eatzy_restaurant_db.dishes SET availability_quantity=200;
-- A real sold-out dish for the negative checkout scenario; the main flow uses dish1.
UPDATE eatzy_restaurant_db.dishes SET availability_quantity=0 WHERE id=2;
UPDATE eatzy_restaurant_db.menu_options SET is_available=1;
-- Keep one optional choice unavailable to demonstrate correct UI/quote validation.
UPDATE eatzy_restaurant_db.menu_options SET is_available=0 WHERE id=3;
UPDATE eatzy_payment_db.vouchers SET remaining_quantity=total_quantity,
    start_date=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 DAY),end_date=DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 YEAR);
INSERT INTO eatzy_payment_db.vouchers(active,code,description,discount_type,discount_value,min_order_value,
    max_discount_amount,remaining_quantity,total_quantity,usage_limit_per_user,start_date,end_date,version)
VALUES(1,'DEMO10','DEMO ONLY: 10 percent food discount','PERCENTAGE',10,20000,20000,100,100,10,
    DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 YEAR),0);

-- All funding is fictional. One explicit opening ledger entry per wallet; no public money-write API.
INSERT INTO eatzy_payment_db.wallets(user_id,balance)
SELECT u.id,0 FROM eatzy_auth_db.users u LEFT JOIN eatzy_payment_db.wallets w ON w.user_id=u.id WHERE w.id IS NULL;
UPDATE eatzy_payment_db.wallets SET balance=CASE WHEN user_id=16 THEN 50000000 ELSE 2000000 END;
INSERT INTO eatzy_payment_db.wallet_transactions(wallet_id,amount,transaction_type,description,status,balance_after,created_at,transaction_date)
SELECT id,balance,'DEPOSIT','DEMO ONLY: fictional opening balance','SUCCESS',balance,UTC_TIMESTAMP(),UTC_TIMESTAMP()
FROM eatzy_payment_db.wallets;
INSERT INTO eatzy_system_config_db.system_configuration(config_key,config_value)
VALUES('DEMO_DATASET_VERSION','20261126-v1');
COMMIT;
