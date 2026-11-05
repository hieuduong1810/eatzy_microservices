-- READ-ONLY: run against a restored COPY first. Output aggregate counts, never emails/OTP/KYC.
-- This is a data audit supplement, NOT permission to baseline an arbitrary schema at V1.
-- Missing databases/tables/columns also mean adoption is not ready; do not skip those checks.
SELECT 'auth.normalized_email_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT LOWER(TRIM(email)) FROM eatzy_auth_db.users GROUP BY LOWER(TRIM(email)) HAVING COUNT(*)>1) d;
-- Auth V6/V7 require explicit duplicate reconciliation; never merge grants/users automatically.
SELECT 'auth.role_name_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT name FROM eatzy_auth_db.roles GROUP BY name HAVING COUNT(*)>1) d;
SELECT 'auth.permission_endpoint_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT api_path,method,module FROM eatzy_auth_db.permissions GROUP BY api_path,method,module HAVING COUNT(*)>1) d;
SELECT 'auth.driver_user_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT user_id FROM eatzy_auth_db.driver_profiles WHERE user_id IS NOT NULL GROUP BY user_id HAVING COUNT(*)>1) d;
SELECT 'auth.pending_otp_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT user_id FROM eatzy_auth_db.email_verifications WHERE is_verified=0 GROUP BY user_id HAVING COUNT(*)>1) d;
SELECT 'auth.legacy_plain_otp' AS finding, COUNT(*) AS rows_found FROM eatzy_auth_db.email_verifications
  WHERE is_verified=0 AND (otp_code IS NULL OR otp_code NOT LIKE '$2%');
SELECT 'payment.wallet_user_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT user_id FROM eatzy_payment_db.wallets GROUP BY user_id HAVING COUNT(*)>1) d;
SELECT 'payment.voucher_code_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT code FROM eatzy_payment_db.vouchers GROUP BY code HAVING COUNT(*)>1) d;
SELECT 'cart.customer_restaurant_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT customer_id,restaurant_id FROM eatzy_cart_db.carts GROUP BY customer_id,restaurant_id HAVING COUNT(*)>1) d;
SELECT 'restaurant.slug_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT slug FROM eatzy_restaurant_db.restaurants WHERE slug IS NOT NULL GROUP BY slug HAVING COUNT(*)>1) d;
SELECT 'restaurant.negative_stock_or_price' AS finding, COUNT(*) AS rows_found FROM eatzy_restaurant_db.dishes
  WHERE availability_quantity<0 OR price<0;
SELECT 'restaurant.type_slug_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT slug FROM eatzy_restaurant_db.restaurant_types WHERE slug IS NOT NULL GROUP BY slug HAVING COUNT(*)>1) d;
SELECT 'restaurant.type_missing_slug' AS finding, COUNT(*) AS rows_found FROM eatzy_restaurant_db.restaurant_types
  WHERE slug IS NULL OR TRIM(slug)='';
SELECT 'interaction.favorite_duplicates' AS finding, COUNT(*) AS groups_found FROM
  (SELECT customer_id,restaurant_id FROM eatzy_interaction_db.favorites GROUP BY customer_id,restaurant_id HAVING COUNT(*)>1) d;
SELECT 'interaction.review_missing_target' AS finding, COUNT(*) AS rows_found FROM eatzy_interaction_db.reviews WHERE target_id IS NULL;
SELECT 'order.legacy_without_saga' AS finding, COUNT(*) AS rows_found FROM eatzy_order_db.orders WHERE request_key IS NULL;
SELECT 'order.unreconciled_active_legacy' AS finding, COUNT(*) AS rows_found FROM eatzy_order_db.orders
  WHERE request_key IS NULL AND order_status NOT IN ('DELIVERED','REJECTED');
