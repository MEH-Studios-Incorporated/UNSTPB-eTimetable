-- Copyright (c) 2026 Multimedia Entertainment Hub LLC
-- SPDX-License-Identifier: LicenseRef-Proprietary

-- This installation's id, made once. The apps compare it before they follow the server
-- to a new address, so an address can only ever lead them to the same database.
CREATE TABLE server_identity (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    single BOOLEAN NOT NULL DEFAULT TRUE UNIQUE CHECK (single)
);
INSERT INTO server_identity DEFAULT VALUES;
