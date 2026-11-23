package com.zodiakk.timetrackservice.schedule.service;

import com.zodiakk.timetrackservice.common.exception.ConflictException;
import com.zodiakk.timetrackservice.common.time.Periods;
import com.zodiakk.timetrackservice.schedule.entity.EmployeeWorkSchedule;
import com.zodiakk.timetrackservice.schedule.entity.WorkSchedule;
import com.zodiakk.timetrackservice.schedule.entity.WorkScheduleDay;
import com.zodiakk.timetrackservice.schedule.exception.WorkScheduleNotFoundException;
import com.zodiakk.timetrackservice.schedule.repository.EmployeeWorkScheduleRepository;
import com.zodiakk.timetrackservice.schedule.repository.WorkScheduleDayRepository;
import com.zodiakk.timetrackservice.schedule.repository.WorkScheduleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ScheduleNormService {

    private final EmployeeWorkScheduleRepository employeeWorkScheduleRepository;

    private final WorkScheduleRepository workScheduleRepository;

    private final WorkScheduleDayRepository workScheduleDayRepository;

    public LocalDate earliestAssignment(UUID employeeId) {
        return employeeWorkScheduleRepository.findAllByEmployeeIdOrderByValidFromDesc(employeeId)
                .stream()
                .map(EmployeeWorkSchedule::getValidFrom)
                .min(LocalDate::compareTo)
                .orElse(null);
    }

    public Map<UUID, LocalDate> earliestAssignments(Collection<UUID> employeeIds) {
        if (employeeIds == null || employeeIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, LocalDate> earliest = new HashMap<>();
        for (EmployeeWorkSchedule assignment : employeeWorkScheduleRepository.findAllByEmployeeIdIn(employeeIds)) {
            if (assignment.getValidFrom() == null) {
                continue;
            }
            earliest.merge(assignment.getEmployeeId(), assignment.getValidFrom(),
                    (left, right) -> left.isBefore(right) ? left : right);
        }
        return earliest;
    }

    @Transactional(readOnly = true)
    public NormCalculation calculateOptional(UUID employeeId, LocalDate periodStart, LocalDate periodEnd) {
        LocalDate[] bounds = Periods.workloadRange(
                periodStart,
                periodEnd,
                earliestAssignment(employeeId),
                null,
                null,
                LocalDate.now()
        );
        if (bounds == null) {
            return new NormCalculation(0, List.of(), List.of());
        }
        return calculate(employeeId, bounds[0], bounds[1]);
    }

    @Transactional(readOnly = true)
    public NormCalculation calculate(UUID employeeId, LocalDate periodStart, LocalDate periodEnd) {
        return calculateAll(Map.of(employeeId, new LocalDate[]{periodStart, periodEnd}))
                .getOrDefault(employeeId, new NormCalculation(0, List.of(), List.of()));
    }

    @Transactional(readOnly = true)
    public Map<UUID, NormCalculation> calculateAll(Map<UUID, LocalDate[]> boundsByEmployee) {
        if (boundsByEmployee == null || boundsByEmployee.isEmpty()) {
            return Map.of();
        }
        for (LocalDate[] bounds : boundsByEmployee.values()) {
            if (bounds != null && bounds[1].isBefore(bounds[0])) {
                throw new ConflictException("Окончание периода не может быть раньше начала");
            }
        }

        List<EmployeeWorkSchedule> assignments = employeeWorkScheduleRepository.findAllByEmployeeIdIn(boundsByEmployee.keySet());
        Map<UUID, List<EmployeeWorkSchedule>> assignmentsByEmployee = assignments.stream()
                .collect(Collectors.groupingBy(
                        EmployeeWorkSchedule::getEmployeeId,
                        LinkedHashMap::new,
                        Collectors.collectingAndThen(Collectors.toList(), list -> {
                            list.sort(Comparator.comparing(EmployeeWorkSchedule::getValidFrom).reversed());
                            return list;
                        })
                ));
        Map<UUID, WorkSchedule> schedules = workScheduleRepository.findAllById(
                assignments.stream().map(EmployeeWorkSchedule::getScheduleId).collect(Collectors.toSet())
        ).stream().collect(Collectors.toMap(WorkSchedule::getId, Function.identity()));
        Map<UUID, Map<Short, Integer>> minutesBySchedule = new HashMap<>();
        for (UUID scheduleId : schedules.keySet()) {
            Map<Short, Integer> byDay = new HashMap<>();
            for (WorkScheduleDay day : workScheduleDayRepository.findAllByScheduleIdOrderByDayOfWeekAsc(scheduleId)) {
                byDay.put(day.getDayOfWeek(), day.getPlannedMinutes() == null ? 0 : day.getPlannedMinutes());
            }
            minutesBySchedule.put(scheduleId, byDay);
        }

        Map<UUID, NormCalculation> result = new LinkedHashMap<>();
        for (Map.Entry<UUID, LocalDate[]> entry : boundsByEmployee.entrySet()) {
            LocalDate[] bounds = entry.getValue();
            if (bounds == null) {
                result.put(entry.getKey(), new NormCalculation(0, List.of(), List.of()));
                continue;
            }
            result.put(
                    entry.getKey(),
                    compute(
                            assignmentsByEmployee.getOrDefault(entry.getKey(), List.of()),
                            schedules,
                            minutesBySchedule,
                            bounds[0],
                            bounds[1]
                    )
            );
        }
        return result;
    }

    private NormCalculation compute(
            List<EmployeeWorkSchedule> assignments,
            Map<UUID, WorkSchedule> schedules,
            Map<UUID, Map<Short, Integer>> minutesBySchedule,
            LocalDate periodStart,
            LocalDate periodEnd
    ) {
        int plannedMinutes = 0;
        List<NormDay> days = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        for (LocalDate date = periodStart; !date.isAfter(periodEnd); date = date.plusDays(1)) {
            EmployeeWorkSchedule assignment = assignmentOn(assignments, date);
            if (assignment == null) {
                days.add(new NormDay(date, 0, null, null));
                warnings.add("На дату %s сотруднику не назначен рабочий график".formatted(date));
                continue;
            }
            WorkSchedule schedule = schedules.get(assignment.getScheduleId());
            if (schedule == null) {
                throw new WorkScheduleNotFoundException(assignment.getScheduleId());
            }
            short dayOfWeek = (short) date.getDayOfWeek().getValue();
            int minutes = minutesBySchedule
                    .getOrDefault(schedule.getId(), Map.of())
                    .getOrDefault(dayOfWeek, 0);
            plannedMinutes += minutes;
            days.add(new NormDay(date, minutes, schedule.getId(), schedule.getName()));
        }

        return new NormCalculation(plannedMinutes, List.copyOf(days), List.copyOf(warnings));
    }

    private EmployeeWorkSchedule assignmentOn(List<EmployeeWorkSchedule> assignments, LocalDate date) {
        return assignments.stream()
                .filter(assignment -> !assignment.getValidFrom().isAfter(date)
                        && (assignment.getValidTo() == null || !assignment.getValidTo().isBefore(date)))
                .findFirst()
                .orElse(null);
    }

    public record NormDay(
            LocalDate date,
            int plannedMinutes,
            UUID scheduleId,
            String scheduleName
    ) {
    }

    public record NormCalculation(
            int plannedMinutes,
            List<NormDay> days,
            List<String> warnings
    ) {
    }
}
