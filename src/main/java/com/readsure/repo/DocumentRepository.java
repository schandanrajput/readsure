package com.readsure.repo;

import com.readsure.model.DocStatus;
import com.readsure.model.DocumentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DocumentRepository extends JpaRepository<DocumentEntity, Long> {
    List<DocumentEntity> findAllByOrderByIdDesc();

    List<DocumentEntity> findByStatusOrderByIdDesc(DocStatus status);

    long countByStatus(DocStatus status);
}
