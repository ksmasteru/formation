-- V10: the platform's question bank (docs/DESIGN.md D-66), apart from each formation's own bank.
-- Global, not owned by a formation: questions given by the platform as a starting point (imported
-- from platform-bank/*.json at startup), each in one of the two branches, with its answer when the
-- file has one. wording: a hash of the normalised wording, one row per question.
create table platform_question (
    id varchar(255) not null,
    branch varchar(16) not null check (branch in ('COMMUN','SPECIALITE')),
    source varchar(300),
    stem TEXT not null,
    options jsonb not null check (jsonb_typeof(options) = 'array' and jsonb_array_length(options) between 2 and 6),
    correct_options varchar(6),
    wording varchar(64) not null,
    created_at timestamp(6) with time zone not null,
    primary key (id),
    constraint ux_platform_question_wording unique (wording)
);
create index idx_platform_question_branch on platform_question (branch);

-- a question of a test drawn from the platform's bank: it stays out of the formation's own bank, and
-- the answer the trainer gives it in a key is remembered for the formation
alter table exam_question add column platform_question_id varchar(255);
alter table exam_question add constraint fk_exam_question_platform foreign key (platform_question_id)
    references platform_question (id) on delete set null;
create index idx_exam_question_platform on exam_question (platform_question_id);
