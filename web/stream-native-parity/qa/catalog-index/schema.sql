-- QA migration only. Do not apply on production before schema/authorization review.
-- The scope MUST be assigned by trusted server code after current entitlement verification.
BEGIN;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE SCHEMA IF NOT EXISTS blofy_web_catalog_qa;
CREATE TABLE IF NOT EXISTS blofy_web_catalog_qa.active_revision (
 scope text PRIMARY KEY CHECK (scope ~ '^[a-f0-9]{64}$'),
 revision text NOT NULL,
 published_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS blofy_web_catalog_qa.items (
 scope text NOT NULL CHECK (scope ~ '^[a-f0-9]{64}$'),
 revision text NOT NULL,
 kind text NOT NULL CHECK(kind IN ('live','movie','series')),
 item_id text NOT NULL CHECK(item_id ~ '^[1-9][0-9]{0,14}$'),
 category_id text NOT NULL,
 title text NOT NULL,
 title_norm text NOT NULL,
 search_norm text NOT NULL,
 document tsvector GENERATED ALWAYS AS (to_tsvector('simple',search_norm)) STORED,
 PRIMARY KEY(scope,revision,kind,item_id)
);
CREATE INDEX IF NOT EXISTS blofy_web_catalog_qa_scope_kind_idx
 ON blofy_web_catalog_qa.items(scope,revision,kind,category_id);
CREATE INDEX IF NOT EXISTS blofy_web_catalog_qa_search_idx
 ON blofy_web_catalog_qa.items USING gin(search_norm gin_trgm_ops);
CREATE INDEX IF NOT EXISTS blofy_web_catalog_qa_title_idx
 ON blofy_web_catalog_qa.items USING gin(title_norm gin_trgm_ops);
-- No raw upstream responses, URLs, credentials, tokens, or playback grants.
-- Keep this schema accessible to the trusted catalog service only.

CREATE INDEX IF NOT EXISTS blofy_web_catalog_qa_fts_idx ON blofy_web_catalog_qa.items USING gin(document);
REVOKE ALL ON SCHEMA blofy_web_catalog_qa FROM PUBLIC;
REVOKE ALL ON ALL TABLES IN SCHEMA blofy_web_catalog_qa FROM PUBLIC;
COMMIT;
