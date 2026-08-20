package com.schoolsaavy.importing.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.List;
import java.util.Map;

/**
 * {@code student_import_errors} — one rejected row, kept verbatim.
 *
 * <p>Both the original cells and the reasons are stored, so a person can see
 * exactly what they typed and exactly what was wrong with it without re-opening
 * the file. That is the difference between an import an admin can fix and one they
 * have to guess at.
 *
 * <p>{@code row_number} is the line in the uploaded file, counting the header as
 * row 1, so it matches what a spreadsheet shows.
 */
@Entity
@Table(name = "student_import_errors")
public class StudentImportError extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_import_id", nullable = false)
    private StudentImport studentImport;

    /** 1-based, header included — the line number a spreadsheet shows. */
    @Column(name = "row_number", nullable = false)
    private int rowNumber;

    /** The cells as uploaded, unmodified. */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "row_data", columnDefinition = "json", nullable = false)
    private Map<String, String> rowData;

    /** Every reason the row was rejected, not only the first. */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "errors", columnDefinition = "json", nullable = false)
    private List<String> errors;

    public StudentImportError() {
    }

    public StudentImportError(StudentImport studentImport, int rowNumber,
                              Map<String, String> rowData, List<String> errors) {
        this.studentImport = studentImport;
        this.rowNumber = rowNumber;
        this.rowData = rowData;
        this.errors = errors;
    }

    public StudentImport getStudentImport() { return studentImport; }

    public void setStudentImport(StudentImport studentImport) { this.studentImport = studentImport; }

    public int getRowNumber() { return rowNumber; }

    public void setRowNumber(int rowNumber) { this.rowNumber = rowNumber; }

    public Map<String, String> getRowData() { return rowData; }

    public void setRowData(Map<String, String> rowData) { this.rowData = rowData; }

    public List<String> getErrors() { return errors; }

    public void setErrors(List<String> errors) { this.errors = errors; }
}
