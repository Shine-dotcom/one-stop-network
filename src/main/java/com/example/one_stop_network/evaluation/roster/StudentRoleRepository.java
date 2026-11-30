package com.example.one_stop_network.evaluation.roster;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StudentRoleRepository extends JpaRepository<StudentRole, Long> {

    Optional<StudentRole> findByStudentId(Long studentId);

    List<StudentRole> findByIdIn(List<Long> ids);

    List<StudentRole> findAllByOrderByRoleLevelDescUpdatedAtDesc();
}
