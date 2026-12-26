-- V7__add_order_delivery_coordinates.sql
-- Adds optional customer delivery coordinates so post-pickup ETA updates track
-- distance to the customer instead of back to the restaurant.

ALTER TABLE orders
    ADD COLUMN delivery_latitude  DOUBLE PRECISION,
    ADD COLUMN delivery_longitude DOUBLE PRECISION;

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_delivery_latitude CHECK (
        delivery_latitude IS NULL OR (delivery_latitude >= -90.0 AND delivery_latitude <= 90.0)
    );

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_delivery_longitude CHECK (
        delivery_longitude IS NULL OR (delivery_longitude >= -180.0 AND delivery_longitude <= 180.0)
    );

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_delivery_coords_paired CHECK (
        (delivery_latitude IS NULL AND delivery_longitude IS NULL)
        OR (delivery_latitude IS NOT NULL AND delivery_longitude IS NOT NULL)
    );
