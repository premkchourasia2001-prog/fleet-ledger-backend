CREATE TABLE IF NOT EXISTS media_assets (
    id BIGSERIAL PRIMARY KEY,
    public_id UUID NOT NULL UNIQUE,
    folder VARCHAR(40) NOT NULL,
    filename VARCHAR(128) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL,
    owner_id BIGINT,
    driver_id BIGINT,
    uploaded_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_media_assets_folder_filename UNIQUE (folder, filename)
);

CREATE INDEX IF NOT EXISTS idx_media_assets_owner_id ON media_assets (owner_id);
CREATE INDEX IF NOT EXISTS idx_media_assets_driver_id ON media_assets (driver_id);