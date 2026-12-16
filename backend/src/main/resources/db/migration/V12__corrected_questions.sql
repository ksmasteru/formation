-- "Corriger" on a question card (DESIGN D-69): the questions of an attempt whose answer the student has
-- seen before the end, in the exam as in practice. Their answers can no longer change (AttemptService).
alter table submission add column corrected_nos jsonb not null default '[]'
    constraint ck_submission_corrected_nos check (jsonb_typeof(corrected_nos) = 'array');
alter table practice_attempt add column corrected_nos jsonb not null default '[]'
    constraint ck_practice_corrected_nos check (jsonb_typeof(corrected_nos) = 'array');
