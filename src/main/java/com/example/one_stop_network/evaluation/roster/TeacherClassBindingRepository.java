package com.example.one_stop_network.evaluation.roster;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TeacherClassBindingRepository extends JpaRepository<TeacherClassBinding, Long> {

    List<TeacherClassBinding> findByUserIdOrderByClassNameAsc(Long userId);

    void deleteByUserId(Long userId);

    boolean existsByUserIdAndClassName(Long userId, String className);
}
