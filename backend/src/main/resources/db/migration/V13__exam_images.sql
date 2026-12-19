-- A test from photos of its pages (docs/DESIGN.md D-70). The trainer sends the photos one by one while
-- the exam is COLLECTING, then "Terminer": the AI reads the questions from the images and proposes an
-- answer for each, which the trainer checks before publishing. Such an exam has no test file.
alter table exam alter column qcm_file_id drop not null;
alter table exam drop constraint exam_status_check;
alter table exam add constraint exam_status_check
    check (status in ('COLLECTING','EXTRACTING','DRAFT','EXTRACTION_FAILED','PUBLISHED'));

-- the photos, in the order of the pages (files of kind QCM: never chunked, never in the Q&A)
create table exam_image (
    exam_id varchar(255) not null references exam (id) on delete cascade,
    page_no integer not null check (page_no >= 1),
    file_id varchar(255) not null references files (id),
    primary key (exam_id, page_no)
);

-- the answer the AI proposed for a question and why, shown on its card for the trainer to check (the
-- key itself stays the trainer's: it starts from these letters)
alter table exam_question add column ai_letters varchar(6);
alter table exam_question add column ai_explanation text;
