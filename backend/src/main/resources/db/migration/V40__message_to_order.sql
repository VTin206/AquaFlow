CREATE TABLE customer_channels (
    id BIGSERIAL PRIMARY KEY,
    channel VARCHAR(20) NOT NULL,
    external_user_id VARCHAR(200) NOT NULL,
    customer_id BIGINT REFERENCES customers(id),
    verified_phone VARCHAR(20),
    phone_verified_at TIMESTAMPTZ,
    pending_phone VARCHAR(20),
    verification_id VARCHAR(64),
    verification_expires_at TIMESTAMPTZ,
    verification_attempts INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_customer_channels_identity UNIQUE(channel, external_user_id),
    CONSTRAINT chk_customer_channels_channel CHECK (channel IN ('ZALO'))
);

CREATE TABLE order_drafts (
    id BIGSERIAL PRIMARY KEY,
    channel VARCHAR(20) NOT NULL,
    customer_id BIGINT REFERENCES customers(id),
    external_user_id VARCHAR(200),
    status VARCHAR(20) NOT NULL DEFAULT 'NEEDS_INFO',
    recipient_name VARCHAR(150),
    recipient_phone VARCHAR(20),
    delivery_address TEXT,
    delivery_area VARCHAR(150),
    requested_delivery_at TIMESTAMPTZ,
    requested_delivery_until TIMESTAMPTZ,
    note VARCHAR(500),
    product_questions TEXT,
    phone_verified BOOLEAN NOT NULL DEFAULT FALSE,
    confirmed_order_id BIGINT UNIQUE REFERENCES orders(id),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_order_drafts_channel CHECK (channel IN ('WEBSITE', 'ZALO')),
    CONSTRAINT chk_order_drafts_owner CHECK (
        (channel = 'WEBSITE' AND customer_id IS NOT NULL AND external_user_id IS NULL)
        OR (channel = 'ZALO' AND external_user_id IS NOT NULL)),
    CONSTRAINT chk_order_drafts_status CHECK (status IN ('NEEDS_INFO', 'READY', 'CONFIRMED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT chk_order_drafts_confirmation CHECK ((status = 'CONFIRMED') = (confirmed_order_id IS NOT NULL)),
    CONSTRAINT chk_order_drafts_delivery_window CHECK (requested_delivery_until IS NULL OR
        (requested_delivery_at IS NOT NULL AND requested_delivery_until > requested_delivery_at
         AND requested_delivery_until <= requested_delivery_at + INTERVAL '12 hours'))
);
CREATE INDEX idx_order_drafts_customer ON order_drafts(customer_id, created_at DESC);
CREATE INDEX idx_order_drafts_external ON order_drafts(channel, external_user_id, created_at DESC);
CREATE INDEX idx_order_drafts_expiry ON order_drafts(status, expires_at);

CREATE TABLE order_draft_items (
    id BIGSERIAL PRIMARY KEY,
    draft_id BIGINT NOT NULL REFERENCES order_drafts(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL REFERENCES products(id),
    quantity INTEGER NOT NULL,
    CONSTRAINT uq_order_draft_items_product UNIQUE(draft_id, product_id),
    CONSTRAINT chk_order_draft_items_quantity CHECK (quantity BETWEEN 1 AND 1000)
);
CREATE INDEX idx_order_draft_items_draft ON order_draft_items(draft_id);

CREATE TABLE chat_messages (
    id BIGSERIAL PRIMARY KEY,
    channel VARCHAR(20) NOT NULL,
    customer_id BIGINT REFERENCES customers(id),
    external_user_id VARCHAR(200),
    direction VARCHAR(12) NOT NULL,
    content TEXT NOT NULL,
    provider_message_id VARCHAR(200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_chat_messages_channel CHECK (channel IN ('WEBSITE', 'ZALO')),
    CONSTRAINT chk_chat_messages_direction CHECK (direction IN ('INBOUND', 'OUTBOUND')),
    CONSTRAINT uq_chat_messages_provider_id UNIQUE(channel, provider_message_id)
);
CREATE INDEX idx_chat_messages_customer ON chat_messages(channel, customer_id, created_at);
CREATE INDEX idx_chat_messages_external ON chat_messages(channel, external_user_id, created_at);
