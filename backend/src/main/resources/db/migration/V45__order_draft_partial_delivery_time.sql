-- Preserve a time window provided in chat before the delivery date is known.
ALTER TABLE order_drafts
    ADD COLUMN pending_start_time TIME,
    ADD COLUMN pending_end_time TIME;
