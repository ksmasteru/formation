-- "S'entraîner sur mes erreurs" (DESIGN D-68): a practice attempt on part of the exam, the questions the
-- student got wrong or left blank in their latest graded attempt. null = the whole exam (every attempt
-- made before this migration).
alter table practice_attempt add column question_nos jsonb
    constraint ck_practice_question_nos
    check (question_nos is null or (jsonb_typeof(question_nos) = 'array' and jsonb_array_length(question_nos) >= 1));

-- One open attempt per student, exam and kind (the whole exam, or my mistakes): a mistakes session
-- does not get in the way of a whole-exam attempt left half done.
drop index ux_practice_one_open;
create unique index ux_practice_one_open on practice_attempt (exam_id, student_id, (question_nos is not null))
    where status = 'IN_PROGRESS';
