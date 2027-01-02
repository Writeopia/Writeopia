-- What a user may do over the whole of Writeopia. The only permission so far is 'system_admin':
-- the use of the admin web app (WriteopiaAdmin). Mirrors
-- backend/core/database/src/main/sqldelight/io/writeopia/sql/UserPermission.sq.
--
-- Run (DB migrate > migrate) before rolling out the auth service that reads it. No route grants
-- the permission; to make someone an admin:
--
--   INSERT INTO user_permission (user_id, permission, granted_at)
--   SELECT id, 'system_admin', (EXTRACT(EPOCH FROM now()) * 1000)::BIGINT
--   FROM user_entity WHERE email = 'someone@example.com';

CREATE TABLE IF NOT EXISTS user_permission (
  user_id TEXT NOT NULL REFERENCES user_entity(id) ON DELETE CASCADE,
  permission TEXT NOT NULL,
  granted_at BIGINT NOT NULL,
  PRIMARY KEY (user_id, permission)
);
