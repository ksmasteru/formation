package com.docuMind.backend.model.enums;

// What a notification is about (docs/DESIGN.md D-60)
public enum NotificationType {
    EXAM_PUBLISHED,   // to the students: a new test to take
    COPY_GRADED,      // to a student: their sent copy is graded (the key was published)
    SCORE_CHANGED,    // to a student: a key fix changed their official score
    COPIES_SENT,      // to the staff: students sent their copy of a test (grouped per test)
    READING_DONE,     // to the uploader: the AI finished reading a test
    READING_FAILED,   // to the uploader: the reading failed
    COURSE_ADDED,     // to the students: a new course to download
    ANNOUNCEMENT      // to every member but its author: an announcement to the formation
}
