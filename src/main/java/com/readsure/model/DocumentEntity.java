package com.readsure.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "documents")
public class DocumentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(nullable = false)
    public String filename;

    public String contentType;

    @Column(length = 100000)
    public String rawText;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public DocStatus status;

    /** Overall confidence 0..1 (weakest required field, reduced for every failed rule). */
    public double confidence;

    /** {@link ExtractedInvoice} as JSON. */
    @Column(length = 20000)
    public String fieldsJson;

    /** List of {@link Issue} as JSON. */
    @Column(length = 8000)
    public String issuesJson;

    /** Which extractor read it: "gemini" or "rules". */
    public String extractor;

    public String uploadedBy;
    public Instant createdAt;
    public String reviewedBy;
    public Instant reviewedAt;

    public DocumentEntity() {
    }
}
