package com.example.one_stop_network.evaluation.roster;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TeacherImportBatchRepository extends JpaRepository<TeacherImportBatch, Long> {

    List<TeacherImportBatch> findAllByOrderByCreatedAtDescIdDesc(Pageable page);
}
