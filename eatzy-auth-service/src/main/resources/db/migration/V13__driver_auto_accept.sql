-- What happens to an offer that the driver does not answer in time.
-- On: it is taken for a yes. Off: the order goes to another driver and this one goes offline.
ALTER TABLE driver_profiles ADD COLUMN auto_accept BIT(1) NOT NULL DEFAULT b'1';
