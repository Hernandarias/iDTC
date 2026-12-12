CREATE SCHEMA IF NOT EXISTS ai_catalog;

CREATE TABLE ai_catalog.ai_source (
    id VARCHAR(255) PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description CLOB,
    program_id VARCHAR(36),
    category VARCHAR(80) NOT NULL,
    origin_type VARCHAR(32) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    created_by_user_id BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE ai_catalog.ai_source_revision (
    id VARCHAR(255) PRIMARY KEY,
    source_id VARCHAR(255) NOT NULL REFERENCES ai_catalog.ai_source(id) ON DELETE CASCADE,
    revision_number INTEGER NOT NULL CHECK (revision_number > 0),
    checksum_sha256 CHAR(64) NOT NULL,
    original_file_name VARCHAR(255) NOT NULL,
    detected_mime_type VARCHAR(160) NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes >= 0),
    status VARCHAR(32) NOT NULL,
    sanitized_error VARCHAR(1000),
    embedding_model VARCHAR(160),
    embedding_dimensions INTEGER,
    active BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    activated_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ai_local_revision_number_uk UNIQUE (source_id, revision_number)
);
CREATE INDEX ai_local_revision_source_idx
    ON ai_catalog.ai_source_revision (source_id, revision_number);

CREATE TABLE ai_catalog.ai_ingestion_job (
    id VARCHAR(255) PRIMARY KEY,
    revision_id VARCHAR(255) NOT NULL UNIQUE
        REFERENCES ai_catalog.ai_source_revision(id) ON DELETE CASCADE,
    status VARCHAR(32) NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE,
    lease_expires_at TIMESTAMP WITH TIME ZONE,
    claim_token VARCHAR(36),
    started_at TIMESTAMP WITH TIME ZONE,
    finished_at TIMESTAMP WITH TIME ZONE,
    sanitized_error VARCHAR(1000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX ai_local_job_runnable_idx
    ON ai_catalog.ai_ingestion_job (status, next_attempt_at, created_at);

CREATE TABLE ai_catalog.ai_source_artifact (
    revision_id VARCHAR(255) PRIMARY KEY
        REFERENCES ai_catalog.ai_source_revision(id) ON DELETE CASCADE,
    content BYTEA NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE ai_catalog.ai_vector_chunk (
    id VARCHAR(255) PRIMARY KEY,
    source_id VARCHAR(255) NOT NULL,
    revision_id VARCHAR(255) NOT NULL,
    revision_checksum CHAR(64) NOT NULL
);
CREATE INDEX ai_local_vector_revision_idx
    ON ai_catalog.ai_vector_chunk (revision_id, revision_checksum);

CREATE INDEX ai_source_program_created_idx ON ai_catalog.ai_source (program_id, created_at);
