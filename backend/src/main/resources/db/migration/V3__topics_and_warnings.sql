-- V3 (docs/DESIGN.md D-46, docs/EXAM_PLAN.md slice 2): the area a question tests, for the trainer's
-- per-topic dashboard; and the extraction's warnings for the review screen (a list of sentences).
alter table exam_question add column topic varchar(80);
alter table exam add column extraction_warnings jsonb;
