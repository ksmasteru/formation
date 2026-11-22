-- V2: exams, their questions and key, submissions and practice attempts (docs/DESIGN.md §4,
-- docs/EXAM_PLAN.md slice 1). Columns match Hibernate's DDL for the entities (checked offline);
-- the foreign keys, checks and the partial unique index are added here.

-- a test of a formation: its test PDF (files, kind QCM) and, later, its answer PDF (kind CORRECTION)
create table exam (
    id varchar(255) not null,
    tenant_id varchar(255) not null,
    title varchar(255) not null,
    qcm_file_id varchar(255) not null,
    correction_file_id varchar(255),
    status varchar(20) not null check (status in ('EXTRACTING','DRAFT','EXTRACTION_FAILED','PUBLISHED')),
    extraction_error TEXT,
    extraction_run varchar(255),
    published_at timestamp(6) with time zone,
    key_published_at timestamp(6) with time zone,
    created_by varchar(255) not null,
    created_at timestamp(6) with time zone not null,
    primary key (id),
    constraint fk_exam_tenant foreign key (tenant_id) references tenant (id),
    constraint fk_exam_qcm_file foreign key (qcm_file_id) references files (id),
    constraint fk_exam_correction_file foreign key (correction_file_id) references files (id)
);
create index idx_exam_tenant_status on exam (tenant_id, status);

-- question_no: the PDF's order, 1..n; source_no: the number printed in the PDF (may skip or repeat)
create table exam_question (
    exam_id varchar(255) not null,
    question_no integer not null check (question_no >= 1),
    source_no integer,
    context TEXT,
    stem TEXT not null,
    options jsonb not null check (jsonb_typeof(options) = 'array' and jsonb_array_length(options) between 2 and 6),
    primary key (exam_id, question_no),
    constraint fk_exam_question_exam foreign key (exam_id) references exam (id) on delete cascade
);

-- sorted letters ("AC"); '' only for a cancelled question
create table answer_key (
    exam_id varchar(255) not null,
    question_no integer not null,
    correct_options varchar(6) not null,
    cancelled boolean not null,
    primary key (exam_id, question_no),
    constraint fk_answer_key_exam foreign key (exam_id) references exam (id) on delete cascade,
    constraint ck_answer_key_letters check (cancelled or correct_options <> '')
);

-- a student's first attempt: one per student and exam, the official score
create table submission (
    id varchar(255) not null,
    tenant_id varchar(255) not null,
    exam_id varchar(255) not null,
    student_id varchar(255) not null,
    answers jsonb not null,
    status varchar(16) not null check (status in ('IN_PROGRESS','GRADED')),
    score integer,
    total integer,
    started_at timestamp(6) with time zone not null,
    graded_at timestamp(6) with time zone,
    primary key (id),
    constraint ux_submission_exam_student unique (exam_id, student_id),
    constraint fk_submission_tenant foreign key (tenant_id) references tenant (id),
    constraint fk_submission_exam foreign key (exam_id) references exam (id),
    constraint fk_submission_student foreign key (student_id) references users (id)
);
create index idx_submission_tenant_exam on submission (tenant_id, exam_id);

-- retakes after a GRADED submission, seen by the student only
create table practice_attempt (
    id varchar(255) not null,
    tenant_id varchar(255) not null,
    exam_id varchar(255) not null,
    student_id varchar(255) not null,
    answers jsonb not null,
    status varchar(16) not null check (status in ('IN_PROGRESS','GRADED')),
    score integer,
    total integer,
    started_at timestamp(6) with time zone not null,
    graded_at timestamp(6) with time zone,
    primary key (id),
    constraint fk_practice_tenant foreign key (tenant_id) references tenant (id),
    constraint fk_practice_exam foreign key (exam_id) references exam (id),
    constraint fk_practice_student foreign key (student_id) references users (id)
);
create index idx_practice_exam_student on practice_attempt (exam_id, student_id);
-- at most one open practice attempt per student and exam
create unique index ux_practice_one_open on practice_attempt (exam_id, student_id) where status = 'IN_PROGRESS';
