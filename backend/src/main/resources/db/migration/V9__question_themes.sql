-- V9: every question in its branch and theme (docs/DESIGN.md D-65), the question bank's base. A
-- test's default branch and theme, chosen at upload: the questions' "Thème :" and "Bloc …" labels
-- become themes of that branch, the others take the default theme. A theme deleted leaves its
-- questions unclassified.
alter table exam_question add column theme_id varchar(255);
alter table exam_question add constraint fk_exam_question_theme foreign key (theme_id) references theme (id) on delete set null;
create index idx_exam_question_theme on exam_question (theme_id);

alter table exam add column branch varchar(16) check (branch in ('COMMUN','SPECIALITE'));
alter table exam add column default_theme_id varchar(255);
alter table exam add constraint fk_exam_default_theme foreign key (default_theme_id) references theme (id) on delete set null;
