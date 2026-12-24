-- V4__align_order_statuses.sql
-- Align order status constraints with the required order state machine:
--   PLACED -> ACCEPTED -> READY -> (ASSIGNED) -> PICKED_UP -> DELIVERED
--   (with controlled CANCELLED transitions)

UPDATE orders
SET status = CASE status
    WHEN 'PENDING' THEN 'PLACED'
    WHEN 'CONFIRMED' THEN 'ACCEPTED'
    WHEN 'PREPARING' THEN 'ACCEPTED'
    WHEN 'READY_FOR_PICKUP' THEN 'READY'
    WHEN 'OUT_FOR_DELIVERY' THEN 'PICKED_UP'
    ELSE status
END
WHERE status IN ('PENDING', 'CONFIRMED', 'PREPARING', 'READY_FOR_PICKUP', 'OUT_FOR_DELIVERY');

UPDATE order_events
SET from_status = CASE from_status
    WHEN 'PENDING' THEN 'PLACED'
    WHEN 'CONFIRMED' THEN 'ACCEPTED'
    WHEN 'PREPARING' THEN 'ACCEPTED'
    WHEN 'READY_FOR_PICKUP' THEN 'READY'
    WHEN 'OUT_FOR_DELIVERY' THEN 'PICKED_UP'
    ELSE from_status
END
WHERE from_status IN ('PENDING', 'CONFIRMED', 'PREPARING', 'READY_FOR_PICKUP', 'OUT_FOR_DELIVERY');

UPDATE order_events
SET to_status = CASE to_status
    WHEN 'PENDING' THEN 'PLACED'
    WHEN 'CONFIRMED' THEN 'ACCEPTED'
    WHEN 'PREPARING' THEN 'ACCEPTED'
    WHEN 'READY_FOR_PICKUP' THEN 'READY'
    WHEN 'OUT_FOR_DELIVERY' THEN 'PICKED_UP'
    ELSE to_status
END
WHERE to_status IN ('PENDING', 'CONFIRMED', 'PREPARING', 'READY_FOR_PICKUP', 'OUT_FOR_DELIVERY');

ALTER TABLE orders
    DROP CONSTRAINT chk_orders_status;

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_status CHECK (status IN (
        'PLACED',
        'ACCEPTED',
        'READY',
        'ASSIGNED',
        'PICKED_UP',
        'DELIVERED',
        'CANCELLED'
    ));

ALTER TABLE order_events
    DROP CONSTRAINT chk_order_events_from_status;

ALTER TABLE order_events
    ADD CONSTRAINT chk_order_events_from_status CHECK (from_status IS NULL OR from_status IN (
        'PLACED',
        'ACCEPTED',
        'READY',
        'ASSIGNED',
        'PICKED_UP',
        'DELIVERED',
        'CANCELLED'
    ));

ALTER TABLE order_events
    DROP CONSTRAINT chk_order_events_to_status;

ALTER TABLE order_events
    ADD CONSTRAINT chk_order_events_to_status CHECK (to_status IN (
        'PLACED',
        'ACCEPTED',
        'READY',
        'ASSIGNED',
        'PICKED_UP',
        'DELIVERED',
        'CANCELLED'
    ));
