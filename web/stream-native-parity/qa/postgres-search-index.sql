-- QA candidate only. Apply on a separate test database before production.
-- Scope keys must come from a verified server-side entitlement decision.
BEGIN;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE SCHEMA IF NOT EXISTS blofy_web_index;
CREATE TABLE IF NOT EXISTS blofy_web_index.catalog_revision (
 scope_key text NOT NULL CHECK (scope_key ~ '^[a-f0-9]{64}$'),
 kind text NOT NULL CHECK (kind IN ('live','movie','series')),
 revision text NOT NULL CHECK (length(revision) BETWEEN 1 AND 128),
 item_count integer NOT NULL CHECK (item_count >= 0),
 published_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(scope_key,kind)
);
CREATE TABLE IF NOT EXISTS blofy_web_index.catalog_item (
 scope_key text NOT NULL CHECK (scope_key ~ '^[a-f0-9]{64}$'),
 kind text NOT NULL CHECK (kind IN ('live','movie','series')),
 item_id text NOT NULL CHECK (item_id ~ '^[1-9][0-9]{0,14}$'),
 category_id text NOT NULL DEFAULT '' CHECK (category_id ~ '^[0-9]{0,18}$'),
 title text NOT NULL,
 search_text text NOT NULL,
 document tsvector GENERATED ALWAYS AS (to_tsvector('simple',search_text)) STORED,
 PRIMARY KEY(scope_key,kind,item_id),
 FOREIGN KEY(scope_key,kind) REFERENCES blofy_web_index.catalog_revision(scope_key,kind) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS bw_catalog_scope_category_idx ON blofy_web_index.catalog_item(scope_key,kind,category_id);
CREATE INDEX IF NOT EXISTS bw_catalog_trgm_idx ON blofy_web_index.catalog_item USING gin(search_text gin_trgm_ops);
CREATE INDEX IF NOT EXISTS bw_catalog_fts_idx ON blofy_web_index.catalog_item USING gin(document);
-- Do not grant access to a browser-facing database role.
REVOKE ALL ON SCHEMA blofy_web_index FROM PUBLIC;
REVOKE ALL ON ALL TABLES IN SCHEMA blofy_web_index FROM PUBLIC;
COMMIT;
