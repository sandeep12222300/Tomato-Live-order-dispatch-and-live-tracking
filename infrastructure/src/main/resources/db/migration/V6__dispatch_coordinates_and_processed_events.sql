-- V6__dispatch_coordinates_and_processed_events.sql
-- Adds restaurant coordinates for geospatial rider selection and an idempotency table
-- for Redis Streams dispatch event consumption.

ALTER TABLE restaurants
    ADD COLUMN latitude  DOUBLE PRECISION,
    ADD COLUMN longitude DOUBLE PRECISION;

ALTER TABLE restaurants
    ADD CONSTRAINT chk_restaurants_latitude CHECK (
        latitude IS NULL OR (latitude >= -90.0 AND latitude <= 90.0)
    );

ALTER TABLE restaurants
    ADD CONSTRAINT chk_restaurants_longitude CHECK (
        longitude IS NULL OR (longitude >= -180.0 AND longitude <= 180.0)
    );

CREATE TABLE processed_dispatch_events (
    event_id     VARCHAR(128) PRIMARY KEY,
    order_id     UUID         NOT NULL,
    event_type   VARCHAR(100) NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT chk_processed_dispatch_event_id_not_blank CHECK (length(btrim(event_id)) > 0),
    CONSTRAINT chk_processed_dispatch_event_type_not_blank CHECK (length(btrim(event_type)) > 0)
);
