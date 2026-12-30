-- Why an administrator refused the store that somebody applied with. The owner reads it and applies again.
ALTER TABLE restaurants ADD COLUMN rejection_reason VARCHAR(500) NULL;
