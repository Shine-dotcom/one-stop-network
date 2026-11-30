package com.example.one_stop_network.evaluation.roster;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StudentOrgUnitRepository extends JpaRepository<StudentOrgUnit, Long> {

    List<StudentOrgUnit> findByEnabledTrueOrderByCollegeAscMajorAscClassNameAsc();

    List<StudentOrgUnit> findAllByOrderByCollegeAscMajorAscClassNameAsc();

    Optional<StudentOrgUnit> findByCollegeAndMajorAndClassName(String college, String major, String className);

    boolean existsByCollegeAndMajorAndClassName(String college, String major, String className);

    List<StudentOrgUnit> findByCollegeAndMajor(String college, String major);

    List<StudentOrgUnit> findByCollege(String college);
}
