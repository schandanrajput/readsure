package com.readsure.gst;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GstInvestigationRepository extends JpaRepository<GstInvestigation, Long> {
    Optional<GstInvestigation> findFirstByFindingIdOrderByIdDesc(Long findingId);
}
