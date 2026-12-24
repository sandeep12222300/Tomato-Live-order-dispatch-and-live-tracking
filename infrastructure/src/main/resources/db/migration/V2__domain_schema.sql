-- V2__domain_schema.sql
-- Normalized domain schema for Tomato Live.
-- Rules:
--   - UUID primary keys (pgcrypto / gen_random_uuid())
--   - UTC timestamps (TIMESTAMPTZ)
--   - Exact numeric amounts (NUMERIC(12, 2))
--   - NO cascading deletes on order, financial, or audit records (ON DELETE RESTRICT)
--   - NO GPS history columns on orders (live location lives in Redis)

-- ── 1. Authentication Users (separated from profiles) ────────────────────────
CREATE TABLE users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(32)  NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT chk_users_email_not_blank CHECK (length(btrim(email)) > 0),
    CONSTRAINT chk_users_password_hash_not_blank CHECK (length(btrim(password_hash)) > 0),
    CONSTRAINT chk_users_role CHECK (role IN ('CUSTOMER', 'RESTAURANT_OWNER', 'RIDER', 'SUPPORT_AGENT', 'ADMIN'))
);

CREATE UNIQUE INDEX uq_users_email_lower ON users (lower(email));

-- ── 2. Customers ─────────────────────────────────────────────────────────────
CREATE TABLE customers (
    id                       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                  UUID         NOT NULL,
    full_name                VARCHAR(150) NOT NULL,
    phone_number             VARCHAR(32)  NOT NULL,
    default_delivery_address VARCHAR(500),
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_customers_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT uq_customers_user_id UNIQUE (user_id),
    CONSTRAINT uq_customers_phone_number UNIQUE (phone_number),
    CONSTRAINT chk_customers_full_name_not_blank CHECK (length(btrim(full_name)) > 0),
    CONSTRAINT chk_customers_phone_not_blank CHECK (length(btrim(phone_number)) > 0)
);

-- ── 3. Restaurants ───────────────────────────────────────────────────────────
CREATE TABLE restaurants (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_user_id UUID         NOT NULL,
    name          VARCHAR(200) NOT NULL,
    address       VARCHAR(500) NOT NULL,
    phone_number  VARCHAR(32)  NOT NULL,
    is_open       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_restaurants_owner_user FOREIGN KEY (owner_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT chk_restaurants_name_not_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT chk_restaurants_address_not_blank CHECK (length(btrim(address)) > 0),
    CONSTRAINT chk_restaurants_phone_not_blank CHECK (length(btrim(phone_number)) > 0)
);

CREATE INDEX idx_restaurants_owner_user_id ON restaurants (owner_user_id);
CREATE INDEX idx_restaurants_open ON restaurants (id) WHERE is_open = TRUE;

-- ── 4. Riders ────────────────────────────────────────────────────────────────
CREATE TABLE riders (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id            UUID         NOT NULL,
    full_name          VARCHAR(150) NOT NULL,
    phone_number       VARCHAR(32)  NOT NULL,
    status             VARCHAR(32)  NOT NULL,
    max_capacity       INTEGER      NOT NULL,
    active_order_count INTEGER      NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_riders_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT uq_riders_user_id UNIQUE (user_id),
    CONSTRAINT uq_riders_phone_number UNIQUE (phone_number),
    CONSTRAINT chk_riders_full_name_not_blank CHECK (length(btrim(full_name)) > 0),
    CONSTRAINT chk_riders_phone_not_blank CHECK (length(btrim(phone_number)) > 0),
    CONSTRAINT chk_riders_status CHECK (status IN ('OFFLINE', 'AVAILABLE', 'ON_DELIVERY')),
    CONSTRAINT chk_riders_max_capacity_positive CHECK (max_capacity > 0),
    CONSTRAINT chk_riders_active_order_count_bounds CHECK (active_order_count >= 0 AND active_order_count <= max_capacity)
);

CREATE INDEX idx_riders_available ON riders (status) WHERE status = 'AVAILABLE';

-- ── 5. Orders (no GPS history stored here) ───────────────────────────────────
CREATE TABLE orders (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id      UUID           NOT NULL,
    restaurant_id    UUID           NOT NULL,
    status           VARCHAR(32)    NOT NULL,
    delivery_address VARCHAR(500)   NOT NULL,
    currency         VARCHAR(3)     NOT NULL,
    subtotal_amount  NUMERIC(12, 2) NOT NULL,
    delivery_fee     NUMERIC(12, 2) NOT NULL DEFAULT 0,
    tax_amount       NUMERIC(12, 2) NOT NULL DEFAULT 0,
    total_amount     NUMERIC(12, 2) NOT NULL,
    placed_at        TIMESTAMPTZ    NOT NULL DEFAULT now(),
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT fk_orders_customer FOREIGN KEY (customer_id) REFERENCES customers (id) ON DELETE RESTRICT,
    CONSTRAINT fk_orders_restaurant FOREIGN KEY (restaurant_id) REFERENCES restaurants (id) ON DELETE RESTRICT,
    CONSTRAINT chk_orders_status CHECK (status IN (
        'PENDING',
        'CONFIRMED',
        'PREPARING',
        'READY_FOR_PICKUP',
        'OUT_FOR_DELIVERY',
        'DELIVERED',
        'CANCELLED'
    )),
    CONSTRAINT chk_orders_delivery_address_not_blank CHECK (length(btrim(delivery_address)) > 0),
    CONSTRAINT chk_orders_currency_iso CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT chk_orders_subtotal_non_negative CHECK (subtotal_amount >= 0),
    CONSTRAINT chk_orders_delivery_fee_non_negative CHECK (delivery_fee >= 0),
    CONSTRAINT chk_orders_tax_non_negative CHECK (tax_amount >= 0),
    CONSTRAINT chk_orders_total_matches_sum CHECK (
        total_amount >= 0 AND total_amount = subtotal_amount + delivery_fee + tax_amount
    )
);

CREATE INDEX idx_orders_customer_placed_at ON orders (customer_id, placed_at DESC);
CREATE INDEX idx_orders_restaurant_status_placed_at ON orders (restaurant_id, status, placed_at DESC);
CREATE INDEX idx_orders_status ON orders (status);

-- ── 6. Order Items ───────────────────────────────────────────────────────────
CREATE TABLE order_items (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id     UUID           NOT NULL,
    menu_item_id VARCHAR(100)   NOT NULL,
    name         VARCHAR(200)   NOT NULL,
    quantity     INTEGER        NOT NULL,
    unit_price   NUMERIC(12, 2) NOT NULL,
    line_total   NUMERIC(12, 2) NOT NULL,
    created_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE RESTRICT,
    CONSTRAINT chk_order_items_menu_item_not_blank CHECK (length(btrim(menu_item_id)) > 0),
    CONSTRAINT chk_order_items_name_not_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT chk_order_items_quantity_positive CHECK (quantity > 0),
    CONSTRAINT chk_order_items_unit_price_non_negative CHECK (unit_price >= 0),
    CONSTRAINT chk_order_items_line_total_exact CHECK (line_total = unit_price * quantity)
);

CREATE INDEX idx_order_items_order_id ON order_items (order_id);

-- ── 7. Order Events (append-only state transition audit) ─────────────────────
CREATE TABLE order_events (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id      UUID         NOT NULL,
    from_status   VARCHAR(32),
    to_status     VARCHAR(32)  NOT NULL,
    actor_user_id UUID,
    reason        VARCHAR(500),
    payload       JSONB,
    occurred_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_order_events_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE RESTRICT,
    CONSTRAINT fk_order_events_actor_user FOREIGN KEY (actor_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT chk_order_events_from_status CHECK (from_status IS NULL OR from_status IN (
        'PENDING',
        'CONFIRMED',
        'PREPARING',
        'READY_FOR_PICKUP',
        'OUT_FOR_DELIVERY',
        'DELIVERED',
        'CANCELLED'
    )),
    CONSTRAINT chk_order_events_to_status CHECK (to_status IN (
        'PENDING',
        'CONFIRMED',
        'PREPARING',
        'READY_FOR_PICKUP',
        'OUT_FOR_DELIVERY',
        'DELIVERED',
        'CANCELLED'
    ))
);

CREATE INDEX idx_order_events_order_occurred_at ON order_events (order_id, occurred_at ASC);

-- ── 8. Payments ──────────────────────────────────────────────────────────────
CREATE TABLE payments (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id           UUID           NOT NULL,
    amount             NUMERIC(12, 2) NOT NULL,
    currency           VARCHAR(3)     NOT NULL,
    status             VARCHAR(32)    NOT NULL,
    method             VARCHAR(32)    NOT NULL,
    provider_reference VARCHAR(128),
    idempotency_key    VARCHAR(128)   NOT NULL,
    initiated_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT fk_payments_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE RESTRICT,
    CONSTRAINT uq_payments_provider_reference UNIQUE (provider_reference),
    CONSTRAINT uq_payments_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT chk_payments_amount_positive CHECK (amount > 0),
    CONSTRAINT chk_payments_currency_iso CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT chk_payments_status CHECK (status IN ('PENDING', 'AUTHORISED', 'CAPTURED', 'FAILED', 'REFUNDED')),
    CONSTRAINT chk_payments_method CHECK (method IN ('CARD', 'WALLET', 'CASH_ON_DELIVERY')),
    CONSTRAINT chk_payments_idempotency_key_not_blank CHECK (length(btrim(idempotency_key)) > 0)
);

CREATE INDEX idx_payments_order_id ON payments (order_id);
CREATE INDEX idx_payments_status ON payments (status);

-- ── 9. Processed Webhooks ────────────────────────────────────────────────────
CREATE TABLE processed_webhooks (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    provider          VARCHAR(64)  NOT NULL,
    external_event_id VARCHAR(128) NOT NULL,
    event_type        VARCHAR(100) NOT NULL,
    payload_hash      VARCHAR(64)  NOT NULL,
    processed_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_processed_webhooks_provider_event UNIQUE (provider, external_event_id),
    CONSTRAINT chk_processed_webhooks_provider_not_blank CHECK (length(btrim(provider)) > 0),
    CONSTRAINT chk_processed_webhooks_event_id_not_blank CHECK (length(btrim(external_event_id)) > 0),
    CONSTRAINT chk_processed_webhooks_event_type_not_blank CHECK (length(btrim(event_type)) > 0),
    CONSTRAINT chk_processed_webhooks_payload_hash_not_blank CHECK (length(btrim(payload_hash)) > 0)
);

-- ── 10. Dispatch Offers ──────────────────────────────────────────────────────
CREATE TABLE dispatch_offers (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id     UUID        NOT NULL,
    rider_id     UUID        NOT NULL,
    status       VARCHAR(32) NOT NULL,
    offered_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at   TIMESTAMPTZ NOT NULL,
    responded_at TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_dispatch_offers_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE RESTRICT,
    CONSTRAINT fk_dispatch_offers_rider FOREIGN KEY (rider_id) REFERENCES riders (id) ON DELETE RESTRICT,
    CONSTRAINT uq_dispatch_offers_order_rider UNIQUE (order_id, rider_id),
    CONSTRAINT chk_dispatch_offers_status CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT chk_dispatch_offers_expires_after_offered CHECK (expires_at > offered_at),
    CONSTRAINT chk_dispatch_offers_responded_after_offered CHECK (responded_at IS NULL OR responded_at >= offered_at)
);

CREATE INDEX idx_dispatch_offers_pending_expiry ON dispatch_offers (expires_at) WHERE status = 'PENDING';
CREATE INDEX idx_dispatch_offers_rider_status ON dispatch_offers (rider_id, status);

-- ── 11. Rider Assignments (one active assignment per order) ──────────────────
CREATE TABLE rider_assignments (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id     UUID        NOT NULL,
    rider_id     UUID        NOT NULL,
    offer_id     UUID,
    status       VARCHAR(32) NOT NULL,
    assigned_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    picked_up_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_rider_assignments_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE RESTRICT,
    CONSTRAINT fk_rider_assignments_rider FOREIGN KEY (rider_id) REFERENCES riders (id) ON DELETE RESTRICT,
    CONSTRAINT fk_rider_assignments_offer FOREIGN KEY (offer_id) REFERENCES dispatch_offers (id) ON DELETE RESTRICT,
    CONSTRAINT chk_rider_assignments_status CHECK (status IN ('ACTIVE', 'PICKED_UP', 'COMPLETED', 'CANCELLED', 'FAILED')),
    CONSTRAINT chk_rider_assignments_picked_up_after_assigned CHECK (
        picked_up_at IS NULL OR picked_up_at >= assigned_at
    ),
    CONSTRAINT chk_rider_assignments_completed_after_assigned CHECK (
        completed_at IS NULL OR completed_at >= assigned_at
    )
);

-- Enforce at most ONE active assignment per order
CREATE UNIQUE INDEX uq_rider_assignments_one_active_per_order
    ON rider_assignments (order_id)
    WHERE status IN ('ACTIVE', 'PICKED_UP');

CREATE INDEX idx_rider_assignments_active_rider
    ON rider_assignments (rider_id, assigned_at DESC)
    WHERE status IN ('ACTIVE', 'PICKED_UP');

-- ── 12. Idempotency Keys ─────────────────────────────────────────────────────
CREATE TABLE idempotency_keys (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scope           VARCHAR(100) NOT NULL,
    key_value       VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    response_status INTEGER,
    response_body   TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_idempotency_keys_scope_key UNIQUE (scope, key_value),
    CONSTRAINT chk_idempotency_keys_scope_not_blank CHECK (length(btrim(scope)) > 0),
    CONSTRAINT chk_idempotency_keys_key_not_blank CHECK (length(btrim(key_value)) > 0),
    CONSTRAINT chk_idempotency_keys_hash_not_blank CHECK (length(btrim(request_hash)) > 0),
    CONSTRAINT chk_idempotency_keys_status_http CHECK (
        response_status IS NULL OR (response_status >= 100 AND response_status <= 599)
    ),
    CONSTRAINT chk_idempotency_keys_expires_after_created CHECK (expires_at > created_at)
);

CREATE INDEX idx_idempotency_keys_expires_at ON idempotency_keys (expires_at);

-- ── 13. Outbox Events (transactional outbox) ─────────────────────────────────
CREATE TABLE outbox_events (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id   UUID         NOT NULL,
    event_type     VARCHAR(100) NOT NULL,
    payload        JSONB        NOT NULL,
    status         VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    retry_count    INTEGER      NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at   TIMESTAMPTZ,
    CONSTRAINT chk_outbox_events_aggregate_type_not_blank CHECK (length(btrim(aggregate_type)) > 0),
    CONSTRAINT chk_outbox_events_event_type_not_blank CHECK (length(btrim(event_type)) > 0),
    CONSTRAINT chk_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    CONSTRAINT chk_outbox_events_retry_non_negative CHECK (retry_count >= 0),
    CONSTRAINT chk_outbox_events_published_consistency CHECK (
        (status = 'PUBLISHED' AND published_at IS NOT NULL)
        OR (status <> 'PUBLISHED' AND published_at IS NULL)
    )
);

CREATE INDEX idx_outbox_events_unpublished
    ON outbox_events (created_at ASC)
    WHERE status = 'PENDING';
