CREATE EXTENSION IF NOT EXISTS vector;
CREATE SCHEMA IF NOT EXISTS ai_vector;
CREATE TABLE ai_vector.vector_store (
    id TEXT PRIMARY KEY,
    content TEXT NOT NULL,
    metadata JSON NOT NULL DEFAULT '{}',
    embedding vector(1536) NOT NULL
);
CREATE INDEX ai_vector_vector_store_hnsw_idx
    ON ai_vector.vector_store
    USING HNSW (embedding vector_cosine_ops);

CREATE SCHEMA IF NOT EXISTS ai_catalog;

CREATE TABLE ai_catalog.ai_source (
    id TEXT PRIMARY KEY,
    name VARCHAR(200) NOT NULL CHECK (btrim(name) <> ''),
    description TEXT,
    program_id VARCHAR(36),
    category VARCHAR(80) NOT NULL CHECK (btrim(category) <> ''),
    origin_type VARCHAR(32) NOT NULL
        CHECK (origin_type IN ('UPLOAD', 'ACADEMIC_SNAPSHOT', 'ALLOWLISTED_URL')),
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX ai_source_enabled_idx
    ON ai_catalog.ai_source (enabled);

CREATE TABLE ai_catalog.ai_source_revision (
    id TEXT PRIMARY KEY,
    source_id TEXT NOT NULL
        REFERENCES ai_catalog.ai_source(id) ON DELETE CASCADE,
    revision_number INTEGER NOT NULL CHECK (revision_number > 0),
    checksum_sha256 CHAR(64) NOT NULL
        CHECK (checksum_sha256 ~ '^[0-9a-f]{64}$'),
    original_file_name VARCHAR(255) NOT NULL CHECK (btrim(original_file_name) <> ''),
    detected_mime_type VARCHAR(160) NOT NULL CHECK (btrim(detected_mime_type) <> ''),
    size_bytes BIGINT NOT NULL CHECK (size_bytes >= 0),
    status VARCHAR(32) NOT NULL
        CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED', 'SUPERSEDED')),
    sanitized_error VARCHAR(1000),
    embedding_model VARCHAR(160),
    embedding_dimensions INTEGER CHECK (embedding_dimensions IS NULL OR embedding_dimensions > 0),
    active BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    activated_at TIMESTAMPTZ,
    CONSTRAINT ai_source_revision_number_uk UNIQUE (source_id, revision_number),
    CONSTRAINT ai_source_revision_active_ck CHECK (NOT active OR status = 'READY'),
    CONSTRAINT ai_source_revision_embedding_ck CHECK (
        (embedding_model IS NULL AND embedding_dimensions IS NULL)
        OR (embedding_model IS NOT NULL AND embedding_dimensions IS NOT NULL)
    )
);

CREATE UNIQUE INDEX ai_source_revision_active_uk
    ON ai_catalog.ai_source_revision (source_id)
    WHERE active;
CREATE INDEX ai_source_revision_source_idx
    ON ai_catalog.ai_source_revision (source_id, revision_number DESC);

CREATE TABLE ai_catalog.ai_ingestion_job (
    id TEXT PRIMARY KEY,
    revision_id TEXT NOT NULL UNIQUE
        REFERENCES ai_catalog.ai_source_revision(id) ON DELETE CASCADE,
    status VARCHAR(32) NOT NULL
        CHECK (status IN ('PENDING', 'PROCESSING', 'SUCCEEDED', 'FAILED')),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at TIMESTAMPTZ,
    lease_expires_at TIMESTAMPTZ,
    claim_token VARCHAR(36),
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    sanitized_error VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX ai_ingestion_job_runnable_idx
    ON ai_catalog.ai_ingestion_job (status, next_attempt_at, created_at);

CREATE TABLE ai_catalog.ai_source_artifact (
    revision_id TEXT PRIMARY KEY
        REFERENCES ai_catalog.ai_source_revision(id) ON DELETE CASCADE,
    content BYTEA NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE ai_vector.vector_store_384 (
    id TEXT PRIMARY KEY,
    content TEXT NOT NULL,
    metadata JSON NOT NULL DEFAULT '{}',
    embedding vector(384) NOT NULL
);
CREATE INDEX ai_vector_vector_store_384_hnsw_idx
    ON ai_vector.vector_store_384
    USING HNSW (embedding vector_cosine_ops);

CREATE INDEX ai_ingestion_job_lease_idx ON ai_catalog.ai_ingestion_job (lease_expires_at);
CREATE INDEX ai_ingestion_job_claim_token_idx ON ai_catalog.ai_ingestion_job (claim_token);
CREATE INDEX ai_source_program_created_idx ON ai_catalog.ai_source (program_id, created_at);
