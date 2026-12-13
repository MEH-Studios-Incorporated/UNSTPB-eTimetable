-- Copyright (c) 2026 Multimedia Entertainment Hub LLC
-- SPDX-License-Identifier: LicenseRef-Proprietary

-- Limits per account that a new code does not reset: codes sent and wrong guesses
-- are counted over one hour from window_started_at, so asking again does not buy
-- more guesses. attempts now counts wrong guesses in the window, not per code.
ALTER TABLE student_password_reset
    ADD COLUMN window_started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN codes_sent INT NOT NULL DEFAULT 1;
