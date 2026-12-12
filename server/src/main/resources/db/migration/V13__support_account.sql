-- Copyright (c) 2026 Multimedia Entertainment Hub LLC
-- SPDX-License-Identifier: LicenseRef-Proprietary

-- The support role Multimedia Entertainment Hub LLC operates (AGENTS.md, section 1):
-- full control except student personal data. is_support marks the one built-in
-- account, which the dashboard cannot disable, delete or demote.
ALTER TABLE admin DROP CONSTRAINT admin_role_check;
ALTER TABLE admin ADD CONSTRAINT admin_role_check CHECK (role IN ('admin', 'editor', 'it', 'support'));
ALTER TABLE admin ADD COLUMN is_support BOOLEAN NOT NULL DEFAULT false;
