-- V8: when a test's results go out (docs/DESIGN.md D-64). Chosen by the trainer once the key is
-- complete: now, or a date and time when the key is published by itself (ResultsReleaseJob) and the
-- copies sent are graded.
alter table exam add column key_release_at timestamp(6) with time zone;
create index idx_exam_key_release on exam (key_release_at) where key_published_at is null;
