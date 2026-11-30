package com.zodiakk.timetrackservice.schedule.repository;

import com.zodiakk.timetrackservice.schedule.entity.EmployeeWorkSchedule;

import org.springframework.data.jpa.repository.*;
import org.springframework.stereotype.Repository;

import java.util.*;

@Repository
public interface EmployeeWorkScheduleRepository extends JpaRepository<EmployeeWorkSchedule, UUID>, JpaSpecificationExecutor<EmployeeWorkSchedule> {

    List<EmployeeWorkSchedule> findAllByEmployeeIdOrderByValidFromDesc(UUID employeeId);

    List<EmployeeWorkSchedule> findAllByEmployeeIdIn(Collection<UUID> employeeIds);

    List<EmployeeWorkSchedule> findAllByScheduleId(UUID scheduleId);
}
