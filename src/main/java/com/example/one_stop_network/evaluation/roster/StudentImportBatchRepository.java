package com.example.one_stop_network.evaluation.roster;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StudentImportBatchRepository extends JpaRepository<StudentImportBatch, Long> {

    List<StudentImportBatch> findAllByOrderByCreatedAtDescIdDesc(Pageable page);

    List<StudentImportBatch> findByStatusOrderByCreatedAtDescIdDesc(StudentImportStatus status);
}
