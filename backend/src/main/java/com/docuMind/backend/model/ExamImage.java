package com.docuMind.backend.model;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

// One photo of a test's pages (docs/DESIGN.md D-70), in page order. The file is a files row of kind
// QCM (never chunked, never in the Q&A). Reached only through an Exam found within the caller's tenant.
@Entity
@Table(name = "exam_image")
@IdClass(ExamImage.Key.class)
public class ExamImage {

    @Id
    @Column(name = "exam_id")
    private String examId;

    @Id
    @Column(name = "page_no")
    private int pageNo;

    @Column(name = "file_id", nullable = false)
    private String fileId;

    protected ExamImage() {} // for JPA

    public ExamImage(String examId, int pageNo, String fileId) {
        this.examId = examId;
        this.pageNo = pageNo;
        this.fileId = fileId;
    }

    public String getExamId() { return examId; }
    public int getPageNo()    { return pageNo; }
    public String getFileId() { return fileId; }

    public static class Key implements Serializable {
        private String examId;
        private int pageNo;

        public Key() {}

        public Key(String examId, int pageNo) {
            this.examId = examId;
            this.pageNo = pageNo;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && pageNo == k.pageNo && Objects.equals(examId, k.examId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(examId, pageNo);
        }
    }
}
