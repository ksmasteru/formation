-- V4: a submission is sent by the student ("Envoyer mes réponses") before the trainer sees it, and
-- graded then, or when the key is published (docs/DESIGN.md D-57): IN_PROGRESS -> SUBMITTED -> GRADED.
-- Practice attempts keep IN_PROGRESS -> GRADED.
alter table submission drop constraint submission_status_check;
alter table submission add constraint submission_status_check check (status in ('IN_PROGRESS','SUBMITTED','GRADED'));
alter table submission add column submitted_at timestamp(6) with time zone;
-- the copies graded so far were sent when they were graded
update submission set submitted_at = graded_at where status = 'GRADED';
