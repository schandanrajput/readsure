package com.readsure.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Append-only record of who did what to a document. */
@Entity
@Table(name = "audit_events")
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long documentId;
    public String actor;
    public String action;

    @Column(length = 2000)
    public String detail;

    public Instant at;

    public AuditEvent() {
    }

    public AuditEvent(Long documentId, String actor, String action, String detail) {
        this.documentId = documentId;
        this.actor = actor;
        this.action = action;
        this.detail = detail;
        this.at = Instant.now();
    }
}
