package com.readsure.gst;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** The saved trace of one agent run, so anyone can see what it looked at and why. */
@Entity
@Table(name = "gst_investigations")
public class GstInvestigation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public Long findingId;
    public String createdBy;
    public Instant createdAt;
    /** "ai", "rule-guided" (no key) or "fallback" (the model failed or broke a limit). */
    public String mode;
    @Column(length = 20000)
    public String stepsJson;
    @Column(length = 4000)
    public String summary;
    public String recommendation;
    @Column(length = 4000)
    public String message;
    @Column(length = 4000)
    public String warningsJson;
    public int modelCalls;
    public long millis;

    public GstInvestigation() {
    }
}
