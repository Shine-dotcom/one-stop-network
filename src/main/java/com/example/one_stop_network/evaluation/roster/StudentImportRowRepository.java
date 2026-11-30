package com.example.one_stop_network.evaluation.roster;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StudentImportRowRepository extends JpaRepository<StudentImportRow, Long> {

    List<StudentImportRow> findByBatchIdOrderByRowNumberAsc(Long batchId);

    List<StudentImportRow> findByBatchIdAndActionOrderByRowNumberAsc(Long batchId, RowAction action);

    long countByBatchIdAndAction(Long batchId, RowAction action);

    void deleteByBatchId(Long batchId);
}
