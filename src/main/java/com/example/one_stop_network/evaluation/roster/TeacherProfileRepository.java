package com.example.one_stop_network.evaluation.roster;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TeacherProfileRepository extends JpaRepository<TeacherProfile, Long> {

    Optional<TeacherProfile> findByEmployeeNo(String employeeNo);

    Optional<TeacherProfile> findByUserId(Long userId);

    List<TeacherProfile> findAllByOrderByEmployeeNoAsc();

    boolean existsByEmployeeNo(String employeeNo);
}
