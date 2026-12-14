-- Copyright (c) 2026 Multimedia Entertainment Hub LLC
-- SPDX-License-Identifier: LicenseRef-Proprietary

-- A token carries several permissions (docs/agent-api.md); the old ones had exactly one.
ALTER TABLE api_token ADD COLUMN scopes TEXT[];
UPDATE api_token SET scopes = ARRAY[scope];
ALTER TABLE api_token ALTER COLUMN scopes SET NOT NULL;
ALTER TABLE api_token DROP COLUMN scope;
