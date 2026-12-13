-- Copyright (c) 2026 Multimedia Entertainment Hub LLC
-- SPDX-License-Identifier: LicenseRef-Proprietary

-- Rich post attachments (image galleries, custom buttons, polls, forms) for
-- announcements and events, plus student poll votes and form responses.

ALTER TABLE announcement
    ADD COLUMN attachments JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN image_hashes TEXT[] NOT NULL DEFAULT '{}';

ALTER TABLE event
    ADD COLUMN attachments JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN image_hashes TEXT[] NOT NULL DEFAULT '{}';

ALTER TABLE compose_draft
    ADD COLUMN extra_image_hashes TEXT[] NOT NULL DEFAULT '{}';

CREATE TABLE poll_vote (
    poll_id TEXT NOT NULL,
    student_id UUID NOT NULL REFERENCES student (id) ON DELETE CASCADE,
    option_ids TEXT[] NOT NULL,
    voted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (poll_id, student_id)
);

CREATE INDEX poll_vote_by_poll ON poll_vote (poll_id);

CREATE TABLE form_response (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    form_id TEXT NOT NULL,
    student_id UUID NOT NULL REFERENCES student (id) ON DELETE CASCADE,
    answers JSONB NOT NULL,
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (form_id, student_id)
);

CREATE INDEX form_response_by_form ON form_response (form_id, submitted_at DESC);
