package com.readsure.gst;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/** One reconciliation: our books on one side, one supplier statement on the other. */
@Entity
@Table(name = "gst_runs")
public class GstRun {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public String sourceName;
    public String createdBy;
    public Instant createdAt;
    public int booksCount;
    public int statementCount;
    public int matched;
    public int needsAttention;
    /** GST in our books that should not be claimed yet because the supplier side does not agree. */
    public BigDecimal creditAtRisk;

    public GstRun() {
    }
}
