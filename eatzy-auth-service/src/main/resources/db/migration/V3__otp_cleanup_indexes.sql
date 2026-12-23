create index idx_otp_delivery_expiry on otp_deliveries (status, expires_at);
create index idx_otp_delivery_cleanup on otp_deliveries (status, created_at);
