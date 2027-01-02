CREATE TABLE document_entity (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  created_at BIGINT NOT NULL,
  last_updated_at BIGINT NOT NULL,
  last_synced BIGINT NOT NULL,
  workspace_id TEXT NOT NULL,
  favorite BOOLEAN NOT NULL,
  parent_document_id TEXT NOT NULL,
  icon TEXT,
  icon_tint INTEGER,
  is_locked BOOLEAN NOT NULL,
  company_id TEXT NULL,
  deleted BOOLEAN NOT NULL,
  published BOOLEAN NOT NULL DEFAULT FALSE,
  header_image TEXT 
);

CREATE TABLE story_step_entity (
  id TEXT PRIMARY KEY,
  local_id TEXT NOT NULL,
  type INTEGER NOT NULL,
  parent_id TEXT,
  url TEXT,
  path TEXT,
  text TEXT,
  checked BOOLEAN NOT NULL,
  position TEXT NOT NULL,
  document_id TEXT NOT NULL,
  is_group BOOLEAN NOT NULL,
  has_inner_steps BOOLEAN NOT NULL,
  background_color INTEGER,
  tags TEXT NOT NULL,
  spans TEXT NOT NULL,
  link_to_document TEXT,
  last_updated_at BIGINT,
  -- How far the step is shifted to the right, 0 to 2 (StoryStep.depth). Production migration in
  -- WriteopiaScripts2/db-migrations/story_step_depth/.
  depth INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE user_entity (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  username TEXT NOT NULL UNIQUE,
  created_at BIGINT NOT NULL,
  email TEXT NOT NULL UNIQUE,
  password TEXT NOT NULL,
  salt TEXT NOT NULL,
  confirmation_code TEXT,
  confirmation_code_expiry BIGINT,
  account_type TEXT NOT NULL DEFAULT 'FREE',
  -- EMAIL_CONFIRMATION_PENDING | ACTIVE | DELETION_PENDING | SUSPENDED - see UserStatus in the app repo.
  status TEXT NOT NULL DEFAULT 'EMAIL_CONFIRMATION_PENDING'
);

-- Sign-up email ownership proofs - see EmailVerification.sq in the backend database module.
CREATE TABLE email_verification (
  email TEXT PRIMARY KEY,
  code TEXT NOT NULL,
  code_expiry BIGINT NOT NULL,
  attempts BIGINT NOT NULL DEFAULT 0,
  created_at BIGINT NOT NULL
);

-- The permissions of a user over the whole of Writeopia (system_admin) - see UserPermission.sq.
CREATE TABLE user_permission (
  user_id TEXT NOT NULL REFERENCES user_entity(id) ON DELETE CASCADE,
  permission TEXT NOT NULL,
  granted_at BIGINT NOT NULL,
  PRIMARY KEY (user_id, permission)
);

CREATE TABLE refresh_token_entity (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES user_entity(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL,
  expires_at BIGINT NOT NULL,
  created_at BIGINT NOT NULL,
  revoked BOOLEAN NOT NULL DEFAULT FALSE,
  rotated_at BIGINT,
  parent_id TEXT
);

CREATE INDEX idx_refresh_token_user_id ON refresh_token_entity(user_id);

CREATE INDEX idx_refresh_token_parent_id ON refresh_token_entity(parent_id);

-- Links a user to an identity at an external provider (Google, Apple). refresh_token and
-- client_id are kept only to revoke an Apple link when the account is deleted.
CREATE TABLE external_identity (
  provider TEXT NOT NULL,
  subject TEXT NOT NULL,
  user_id TEXT NOT NULL REFERENCES user_entity(id) ON DELETE CASCADE,
  created_at BIGINT NOT NULL,
  refresh_token TEXT,
  client_id TEXT,
  PRIMARY KEY(provider, subject)
);

CREATE INDEX idx_external_identity_user_id ON external_identity(user_id);

-- The Stripe customer of a user and their subscription (billing service).
CREATE TABLE billing_customer (
  user_id TEXT PRIMARY KEY REFERENCES user_entity(id) ON DELETE CASCADE,
  stripe_customer_id TEXT NOT NULL UNIQUE,
  stripe_subscription_id TEXT,
  status TEXT,
  current_period_end BIGINT,
  premium_granted BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at BIGINT NOT NULL,
  checkout_session_id TEXT
);

-- The Google Play subscriptions bought in the Android app (billing service).
CREATE TABLE google_play_subscription (
  purchase_token TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES user_entity(id) ON DELETE CASCADE,
  product_id TEXT NOT NULL,
  state TEXT NOT NULL,
  expiry_time BIGINT,
  premium_granted BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at BIGINT NOT NULL,
  observed_at BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_google_play_subscription_user_id ON google_play_subscription(user_id);

-- The App Store subscriptions bought in the native iOS/macOS app (billing service).
CREATE TABLE app_store_subscription (
  original_transaction_id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES user_entity(id) ON DELETE CASCADE,
  product_id TEXT NOT NULL,
  status TEXT NOT NULL,
  expires_at BIGINT,
  auto_renew BOOLEAN NOT NULL DEFAULT TRUE,
  environment TEXT NOT NULL DEFAULT 'Production',
  premium_granted BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at BIGINT NOT NULL,
  observed_at BIGINT NOT NULL DEFAULT 0,
  reconciled_at BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_app_store_subscription_user_id ON app_store_subscription(user_id);

-- Stripe webhook events already handled.
CREATE TABLE billing_event (
  event_id TEXT PRIMARY KEY,
  type TEXT NOT NULL,
  processed_at BIGINT NOT NULL
);

CREATE TABLE company_entity (
  domain TEXT PRIMARY KEY,
  name TEXT NOT NULL
);

CREATE TABLE workspace_entity (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  icon TEXT,
  icon_tint INTEGER,
  status TEXT NOT NULL DEFAULT 'ACTIVE'
);

CREATE TABLE folder_entity (
  id TEXT PRIMARY KEY,
  parent_id TEXT NOT NULL,
  workspace_id TEXT NOT NULL,
  title TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  last_updated_at BIGINT,
  last_synced_at BIGINT,
  favorite BOOLEAN NOT NULL,
  icon TEXT,
  icon_tint INTEGER,
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  deleted_at BIGINT
);

CREATE TABLE document_tag_entity (
  id TEXT PRIMARY KEY,
  workspace_id TEXT NOT NULL,
  name TEXT NOT NULL,
  description TEXT NOT NULL,
  created_at BIGINT NOT NULL,
  last_updated_at BIGINT NOT NULL,
  deleted BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE document_tag_link (
  document_id TEXT NOT NULL,
  tag_id TEXT NOT NULL,
  workspace_id TEXT NOT NULL,
  PRIMARY KEY (document_id, tag_id)
);

CREATE TABLE workspace_header_image_entity (
  id TEXT PRIMARY KEY,
  workspace_id TEXT NOT NULL,
  url TEXT NOT NULL,
  created_by TEXT NOT NULL,
  created_at BIGINT NOT NULL
);

CREATE TABLE workspace_to_user (
    workspace_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    role TEXT NOT NULL,
    PRIMARY KEY(workspace_id, user_id)
);

CREATE TABLE user_favorite_entity (
  user_id TEXT NOT NULL,
  document_id TEXT NOT NULL,
  workspace_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, document_id)
);

CREATE TABLE user_legal_acceptance (
  user_id TEXT NOT NULL,
  document_type TEXT NOT NULL,
  version TEXT NOT NULL,
  accepted_at BIGINT NOT NULL,
  PRIMARY KEY (user_id, document_type, version)
);

-- Non-partitioned here for local dev simplicity. Production (Cloud SQL) uses a
-- RANGE-partitioned version, see backend/core/database/scripts/sync_event_partitioning.sql.
CREATE TABLE sync_event (
  id TEXT NOT NULL,
  workspace_id TEXT NOT NULL,
  event_type TEXT NOT NULL,
  entity_id TEXT NOT NULL,
  old_parent_id TEXT,
  new_parent_id TEXT,
  created_at BIGINT NOT NULL,
  user_id TEXT NOT NULL,
  PRIMARY KEY (id, created_at)
);

CREATE TABLE workspace_tutorial_status (
  workspace_id TEXT NOT NULL,
  user_id TEXT NOT NULL,
  tutorials_created INTEGER NOT NULL DEFAULT 0,
  created_at BIGINT NOT NULL,
  PRIMARY KEY(workspace_id, user_id)
);

-- Account-deletion saga: transactional outbox. See backend/core/database/.../OutboxEvent.sq
-- and WriteopiaScripts2/db-migrations/account_deletion_saga/ for the Debezium wiring.
CREATE TABLE outbox_event (
  id TEXT PRIMARY KEY,
  aggregate_type TEXT NOT NULL,
  aggregate_id TEXT NOT NULL,
  event_type TEXT NOT NULL,
  topic TEXT NOT NULL,
  payload TEXT NOT NULL,
  created_at BIGINT NOT NULL
);

-- Account-deletion saga: one row per deletion request, keyed by user_id. See AccountDeletion.sq.
CREATE TABLE account_deletion (
  user_id TEXT PRIMARY KEY,
  user_email TEXT NOT NULL,
  user_name TEXT NOT NULL,
  status TEXT NOT NULL,
  requested_at BIGINT NOT NULL,
  workspaces_completed_at BIGINT,
  media_completed_at BIGINT,
  billing_completed_at BIGINT,
  completed_at BIGINT
);

-- Account-deletion saga: one row per (user, workspace). See AccountDeletionWorkspace.sq.
CREATE TABLE account_deletion_workspace (
  user_id TEXT NOT NULL,
  workspace_id TEXT NOT NULL,
  action TEXT NOT NULL,
  completed BOOLEAN NOT NULL DEFAULT FALSE,
  completed_at BIGINT,
  PRIMARY KEY (user_id, workspace_id)
);

CREATE TABLE ai_usage (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  operation_type TEXT NOT NULL,
  input_tokens INTEGER NOT NULL,
  output_tokens INTEGER NOT NULL,
  total_tokens INTEGER NOT NULL,
  model TEXT NOT NULL,
  created_at BIGINT NOT NULL
);

-- Indexes for common query patterns
-- The presentations the cloud AI is making, in the background (WebPresentationJobEntity.sq).
CREATE TABLE web_presentation_job_entity (
  id TEXT PRIMARY KEY,
  workspace_id TEXT NOT NULL,
  document_id TEXT NOT NULL,
  user_id TEXT NOT NULL,
  kind TEXT NOT NULL DEFAULT 'generate',
  status TEXT NOT NULL,
  presentation_id TEXT,
  error TEXT,
  created_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL
);
CREATE INDEX idx_web_presentation_job_user_document ON web_presentation_job_entity(user_id, document_id);
CREATE INDEX idx_web_presentation_job_user_created ON web_presentation_job_entity(user_id, created_at);
CREATE INDEX idx_web_presentation_job_presentation ON web_presentation_job_entity(presentation_id);

-- Presentations written as web pages (WebPresentationEntity.sq); the page is in the bucket.
CREATE TABLE web_presentation_entity (
  id TEXT PRIMARY KEY,
  document_id TEXT NOT NULL,
  workspace_id TEXT NOT NULL,
  folder_id TEXT NOT NULL DEFAULT 'root',
  user_id TEXT NOT NULL,
  title TEXT NOT NULL,
  url TEXT NOT NULL,
  size_bytes BIGINT NOT NULL,
  created_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL,
  published BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE user_presentation_favorite_entity (
  user_id TEXT NOT NULL,
  presentation_id TEXT NOT NULL,
  workspace_id TEXT NOT NULL,
  created_at BIGINT NOT NULL,
  PRIMARY KEY (user_id, presentation_id)
);

-- Who, outside a workspace, may open one of its items (ItemAccessEntity.sq).
CREATE TABLE item_access_entity (
  id TEXT PRIMARY KEY,
  item_type TEXT NOT NULL,
  item_id TEXT NOT NULL,
  workspace_id TEXT NOT NULL,
  email TEXT NOT NULL,
  invited_by TEXT NOT NULL,
  created_at BIGINT NOT NULL,
  UNIQUE (item_type, item_id, email)
);

-- The invitation emails of the last day, to limit them (ItemInvitationEntity.sq).
CREATE TABLE item_invitation_entity (
  user_id TEXT NOT NULL,
  created_at BIGINT NOT NULL
);

CREATE INDEX idx_document_workspace_id ON document_entity(workspace_id);
CREATE INDEX idx_document_parent_id ON document_entity(parent_document_id);
CREATE INDEX idx_folder_workspace_id ON folder_entity(workspace_id);
CREATE INDEX idx_folder_parent_id ON folder_entity(parent_id);
CREATE INDEX idx_document_tag_workspace_id ON document_tag_entity(workspace_id);
CREATE INDEX idx_document_tag_link_document_id ON document_tag_link(document_id);
CREATE UNIQUE INDEX idx_workspace_header_image_workspace_url ON workspace_header_image_entity(workspace_id, url);
CREATE INDEX idx_story_step_document_id ON story_step_entity(document_id);
-- Full-text search over the text of the story steps (global search). Expression index: the
-- query in backend/core/database/.../search/StoryStepSearchStore.kt uses the same expression
-- word for word. Mirrored in WriteopiaScripts2/db-migrations/story_step_search/ (production).
CREATE INDEX IF NOT EXISTS idx_story_step_text_fts ON story_step_entity USING GIN (to_tsvector('simple', coalesce(text, '')));
CREATE INDEX idx_workspace_to_user_user_id ON workspace_to_user(user_id);
CREATE INDEX idx_sync_event_workspace_id ON sync_event(workspace_id);
CREATE INDEX idx_ai_usage_user_id ON ai_usage(user_id);
CREATE INDEX idx_web_presentation_workspace_document ON web_presentation_entity(workspace_id, document_id);
CREATE INDEX idx_item_access_workspace ON item_access_entity(workspace_id);
CREATE INDEX idx_item_access_email ON item_access_entity(email);
CREATE INDEX idx_item_invitation_user ON item_invitation_entity(user_id, created_at);
CREATE INDEX idx_ai_usage_created_at ON ai_usage(created_at);
CREATE INDEX idx_account_deletion_status ON account_deletion(status);
CREATE INDEX idx_account_deletion_workspace_user_id ON account_deletion_workspace(user_id);

-- Embeddings (pgvector). These two tables live outside the SQLDelight schema, since its
-- PostgreSQL dialect has no `vector` type: they are mirrored in
-- backend/core/embeddings/.../PgVectorEmbeddingStore.kt (ddl) and in
-- WriteopiaScripts2/db-migrations/document_embeddings/1_schema.sql (production).
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS document_embedding (
  document_id   TEXT PRIMARY KEY,
  workspace_id  TEXT NOT NULL,
  model         TEXT NOT NULL,
  embedding     vector(768) NOT NULL,
  source_title  TEXT NOT NULL,
  source_text   TEXT NOT NULL,
  embedded_at   BIGINT NOT NULL,
  checked_at    BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_document_embedding_workspace_id ON document_embedding(workspace_id);

CREATE TABLE IF NOT EXISTS folder_embedding (
  folder_id       TEXT PRIMARY KEY,
  workspace_id    TEXT NOT NULL,
  model           TEXT NOT NULL,
  embedding       vector(768) NOT NULL,
  kind            TEXT NOT NULL,
  document_count  INTEGER NOT NULL,
  source_title    TEXT NOT NULL,
  updated_at      BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_folder_embedding_workspace_id ON folder_embedding(workspace_id);

-- The steps deleted in a workspace, kept so every device learns of the deletion. Partitioned
-- by month of deletion; locally the service creates each month's partition on first use
-- (production hands that to pg_partman, see the WriteopiaScripts2 README). Mirrored in
-- backend/core/database/.../tombstone/StoryStepTombstoneStore.kt (ddl) and in
-- WriteopiaScripts2/db-migrations/story_step_tombstones/ (production).
CREATE TABLE IF NOT EXISTS story_step_tombstone (
  step_id       TEXT NOT NULL,
  document_id   TEXT NOT NULL,
  workspace_id  TEXT NOT NULL,
  deleted_at    BIGINT NOT NULL,
  PRIMARY KEY (step_id, deleted_at)
) PARTITION BY RANGE (deleted_at);

CREATE INDEX IF NOT EXISTS idx_story_step_tombstone_workspace_deleted_at ON story_step_tombstone (workspace_id, deleted_at);
CREATE INDEX IF NOT EXISTS idx_story_step_tombstone_document_deleted_at ON story_step_tombstone (document_id, deleted_at);
