package com.readsure.gst;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/** The result for one invoice in a run, and what a person decided about it. */
@Entity
@Table(name = "gst_findings")
public class GstFinding {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public Long runId;
    /** {@link Reconciler.Reason} name. */
    public String reason;
    public String party;
    public String invoiceNo;
    public BigDecimal booksTax;
    public BigDecimal supplierTax;
    /** GST at risk for this invoice (0 when matched). */
    public BigDecimal atRisk;
    /** Our own invoice, when the finding has a books side. */
    public Long documentId;
    public String suggestedAction;
    @Column(length = 2000)
    public String explanation;
    @Column(length = 4000)
    public String draft;
    /** OPEN until a person decides: ACCEPTED, PENDING or REJECTED. */
    public String decision;
    public String decidedBy;
    public Instant decidedAt;

    public GstFinding() {
    }
}
