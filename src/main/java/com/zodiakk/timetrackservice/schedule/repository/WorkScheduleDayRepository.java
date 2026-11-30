package com.zodiakk.timetrackservice.schedule.repository;

import com.zodiakk.timetrackservice.schedule.entity.WorkScheduleDay;

import org.springframework.data.jpa.repository.*;
import org.springframework.stereotype.Repository;

import java.util.*;

@Repository
public interface WorkScheduleDayRepository extends JpaRepository<WorkScheduleDay, UUID>, JpaSpecificationExecutor<WorkScheduleDay> {

    List<WorkScheduleDay> findAllByScheduleIdOrderByDayOfWeekAsc(UUID scheduleId);

    void deleteAllByScheduleId(UUID scheduleId);
}
