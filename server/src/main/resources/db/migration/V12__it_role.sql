-- Copyright (c) 2026 Multimedia Entertainment Hub LLC
-- SPDX-License-Identifier: LicenseRef-Proprietary

-- A dashboard role for the university's IT: the server's state and the system log only.
ALTER TABLE admin DROP CONSTRAINT admin_role_check;
ALTER TABLE admin ADD CONSTRAINT admin_role_check CHECK (role IN ('admin', 'editor', 'it'));
