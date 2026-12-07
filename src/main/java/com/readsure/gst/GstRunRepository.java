package com.readsure.gst;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GstRunRepository extends JpaRepository<GstRun, Long> {
    List<GstRun> findAllByOrderByIdDesc();
}
