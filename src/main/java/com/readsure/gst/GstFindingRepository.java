package com.readsure.gst;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GstFindingRepository extends JpaRepository<GstFinding, Long> {
    List<GstFinding> findByRunIdOrderByIdAsc(Long runId);
}
