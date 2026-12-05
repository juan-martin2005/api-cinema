-- Performance indexes for booking lookups, global pagination, and payment reconciliation.
CREATE INDEX IF NOT EXISTS idx_bookings_show_time_entity_id ON bookings (show_time_entity_id);
CREATE INDEX IF NOT EXISTS idx_booking_details_booking_id ON booking_details (booking_id);
CREATE INDEX IF NOT EXISTS idx_bookings_payment_status ON bookings (payment_status);
CREATE INDEX IF NOT EXISTS idx_bookings_status_expired_at ON bookings (booking_status, expired_at);
CREATE INDEX IF NOT EXISTS idx_payment_attempts_state_updated_at ON payment_attempts (state, updated_at);
CREATE INDEX IF NOT EXISTS idx_bookings_creat_at ON bookings (creat_at);
