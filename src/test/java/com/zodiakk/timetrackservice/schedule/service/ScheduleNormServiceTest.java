package com.zodiakk.timetrackservice.schedule.service;

import com.zodiakk.timetrackservice.common.exception.ConflictException;
import com.zodiakk.timetrackservice.schedule.entity.EmployeeWorkSchedule;
import com.zodiakk.timetrackservice.schedule.entity.WorkSchedule;
import com.zodiakk.timetrackservice.schedule.entity.WorkScheduleDay;
import com.zodiakk.timetrackservice.schedule.repository.EmployeeWorkScheduleRepository;
import com.zodiakk.timetrackservice.schedule.repository.WorkScheduleDayRepository;
import com.zodiakk.timetrackservice.schedule.repository.WorkScheduleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleNormServiceTest {

    @Mock
    private EmployeeWorkScheduleRepository employeeWorkScheduleRepository;

    @Mock
    private WorkScheduleRepository workScheduleRepository;

    @Mock
    private WorkScheduleDayRepository workScheduleDayRepository;

    @InjectMocks
    private ScheduleNormService service;

    @Test
    void calculateUsesAssignedScheduleAndWarnsWhenMissing() {
        UUID employeeId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        LocalDate monday = LocalDate.of(2026, 10, 19);
        LocalDate tuesday = monday.plusDays(1);

        EmployeeWorkSchedule assignment = new EmployeeWorkSchedule();
        assignment.setEmployeeId(employeeId);
        assignment.setScheduleId(scheduleId);
        assignment.setValidFrom(monday);
        assignment.setValidTo(monday);
        WorkSchedule schedule = new WorkSchedule();
        schedule.setId(scheduleId);
        schedule.setName("STANDARD_40");
        WorkScheduleDay mondayPlan = new WorkScheduleDay();
        mondayPlan.setDayOfWeek((short) 1);
        mondayPlan.setPlannedMinutes(480);

        when(employeeWorkScheduleRepository.findAllByEmployeeIdIn(any()))
                .thenReturn(List.of(assignment));
        when(workScheduleRepository.findAllById(any())).thenReturn(List.of(schedule));
        when(workScheduleDayRepository.findAllByScheduleIdOrderByDayOfWeekAsc(scheduleId))
                .thenReturn(List.of(mondayPlan));

        ScheduleNormService.NormCalculation result = service.calculate(employeeId, monday, tuesday);

        assertEquals(480, result.plannedMinutes());
        assertEquals(2, result.days().size());
        assertTrue(result.warnings().getFirst().contains(tuesday.toString()));
    }

    @Test
    void optionalRangeUsesAssignmentStartThroughToday() {
        UUID employeeId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        LocalDate assigned = LocalDate.now().minusDays(2);
        EmployeeWorkSchedule assignment = new EmployeeWorkSchedule();
        assignment.setEmployeeId(employeeId);
        assignment.setScheduleId(scheduleId);
        assignment.setValidFrom(assigned);
        WorkSchedule schedule = new WorkSchedule();
        schedule.setId(scheduleId);
        schedule.setName("STANDARD_40");
        WorkScheduleDay plan = new WorkScheduleDay();
        plan.setPlannedMinutes(480);

        when(employeeWorkScheduleRepository.findAllByEmployeeIdOrderByValidFromDesc(employeeId))
                .thenReturn(List.of(assignment));
        when(employeeWorkScheduleRepository.findAllByEmployeeIdIn(any()))
                .thenReturn(List.of(assignment));
        when(workScheduleRepository.findAllById(any())).thenReturn(List.of(schedule));
        when(workScheduleDayRepository.findAllByScheduleIdOrderByDayOfWeekAsc(scheduleId)).thenReturn(
                java.util.stream.IntStream.rangeClosed(1, 7)
                        .mapToObj(day -> {
                            WorkScheduleDay weekDay = new WorkScheduleDay();
                            weekDay.setDayOfWeek((short) day);
                            weekDay.setPlannedMinutes(480);
                            return weekDay;
                        })
                        .toList()
        );

        ScheduleNormService.NormCalculation result = service.calculateOptional(employeeId, null, null);

        assertEquals(3 * 480, result.plannedMinutes());
    }

    @Test
    void calculateRejectsInvertedRange() {
        LocalDate start = LocalDate.of(2026, 10, 20);
        assertThrows(ConflictException.class, () -> service.calculate(UUID.randomUUID(), start, start.minusDays(1)));
    }
}
