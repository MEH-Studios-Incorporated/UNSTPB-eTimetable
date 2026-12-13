-- Copyright (c) 2026 Multimedia Entertainment Hub LLC
-- SPDX-License-Identifier: LicenseRef-Proprietary

-- Expression indexes for looking up a poll or form id from rich post attachments
-- without scanning every announcement or event row.

CREATE INDEX announcement_poll_id ON announcement ((attachments -> 'poll' ->> 'id'))
    WHERE attachments ? 'poll';

CREATE INDEX announcement_form_id ON announcement ((attachments -> 'form' ->> 'id'))
    WHERE attachments ? 'form';

CREATE INDEX event_poll_id ON event ((attachments -> 'poll' ->> 'id'))
    WHERE attachments ? 'poll';

CREATE INDEX event_form_id ON event ((attachments -> 'form' ->> 'id'))
    WHERE attachments ? 'form';
