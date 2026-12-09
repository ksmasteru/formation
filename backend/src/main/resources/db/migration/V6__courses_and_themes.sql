-- V6: courses and themes (docs/DESIGN.md D-61, D-62). A formation's themes, each in one of the two
-- branches (Commun, Spécialité). A course is a PDF to download (files, kind LESSON: never chunked nor
-- embedded) with a title and a theme. A test can be tagged with any themes, of either branch.
alter table files drop constraint files_kind_check;
alter table files add constraint files_kind_check check (kind in ('COURSE','QCM','CORRECTION','LESSON'));

create table theme (
    id varchar(255) not null,
    tenant_id varchar(255) not null,
    branch varchar(16) not null check (branch in ('COMMUN','SPECIALITE')),
    name varchar(80) not null,
    created_at timestamp(6) with time zone not null,
    primary key (id),
    constraint fk_theme_tenant foreign key (tenant_id) references tenant (id)
);
-- one theme per name in a branch, whatever the case
create unique index ux_theme_tenant_branch_name on theme (tenant_id, branch, lower(name));

create table course (
    id varchar(255) not null,
    tenant_id varchar(255) not null,
    title varchar(255) not null,
    theme_id varchar(255) not null,
    file_id varchar(255) not null,
    uploaded_by varchar(255) not null,
    created_at timestamp(6) with time zone not null,
    primary key (id),
    constraint fk_course_tenant foreign key (tenant_id) references tenant (id),
    constraint fk_course_theme foreign key (theme_id) references theme (id),
    constraint fk_course_file foreign key (file_id) references files (id)
);
create index idx_course_tenant_created on course (tenant_id, created_at desc);

create table exam_theme (
    exam_id varchar(255) not null,
    theme_id varchar(255) not null,
    primary key (exam_id, theme_id),
    constraint fk_exam_theme_exam foreign key (exam_id) references exam (id) on delete cascade,
    constraint fk_exam_theme_theme foreign key (theme_id) references theme (id) on delete cascade
);
