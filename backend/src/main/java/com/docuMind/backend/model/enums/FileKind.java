package com.docuMind.backend.model.enums;

// What a stored file is for (docs/DESIGN.md §5.2). Only COURSE files are chunked and embedded, so
// the content of a QCM or a CORRECTION can never reach the Q&A.
public enum FileKind {
    COURSE,     // a course document: listed, readable by every member, searchable by the Q&A
    QCM,        // an exam's question paper (Exam.qcm_file_id)
    CORRECTION, // an exam's answer PDF (Exam.correction_file_id): staff only (D-51)
    LESSON      // a course of the "Cours" tab (Course.file_id): a PDF to download, never chunked (D-61)
}
