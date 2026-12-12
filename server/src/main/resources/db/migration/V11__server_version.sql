-- Copyright (c) 2026 Multimedia Entertainment Hub LLC
-- SPDX-License-Identifier: LicenseRef-Proprietary

-- The version that started last, so a start can tell an update or a rollback from a restart.
ALTER TABLE server_identity ADD COLUMN version TEXT;
