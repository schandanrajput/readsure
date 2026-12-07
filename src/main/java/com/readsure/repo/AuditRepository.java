package com.readsure.repo;

import com.readsure.model.AuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditRepository extends JpaRepository<AuditEvent, Long> {
    List<AuditEvent> findByDocumentIdOrderByIdAsc(Long documentId);
}
