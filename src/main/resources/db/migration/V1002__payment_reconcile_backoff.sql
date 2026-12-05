ALTER TABLE bookings ADD COLUMN IF NOT EXISTS reconcile_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS next_reconcile_at TIMESTAMP NULL;
CREATE INDEX IF NOT EXISTS booking_reconcile_schedule ON bookings(next_reconcile_at NULLS FIRST, creat_at);
