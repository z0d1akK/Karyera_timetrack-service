package com.zodiakk.timetrackservice.workload.service;

import com.zodiakk.timetrackservice.common.enums.TimeEntryStatus;
import com.zodiakk.timetrackservice.common.time.Periods;
import com.zodiakk.timetrackservice.common.tx.ReadTransactions;
import com.zodiakk.timetrackservice.integration.project.service.ProjectDirectoryService;
import com.zodiakk.timetrackservice.schedule.service.ScheduleNormService;
import com.zodiakk.timetrackservice.security.access.TimetrackAccess;
import com.zodiakk.timetrackservice.timeentry.entity.TimeEntry;
import com.zodiakk.timetrackservice.timeentry.repository.TimeEntryRepository;
import com.zodiakk.timetrackservice.workload.dto.DailySummaryDayDto;
import com.zodiakk.timetrackservice.workload.dto.DailySummaryResponseDto;
import com.zodiakk.timetrackservice.workload.dto.EmployeeWorkloadResponseDto;
import com.zodiakk.timetrackservice.workload.dto.ProjectEmployeeMinutesDto;
import com.zodiakk.timetrackservice.workload.dto.ProjectMinutesDto;
import com.zodiakk.timetrackservice.workload.dto.ProjectTimeSummaryResponseDto;
import com.zodiakk.timetrackservice.workload.dto.TeamWorkloadResponseDto;
import com.zodiakk.timetrackservice.workload.dto.WorkCalendarDayDto;
import com.zodiakk.timetrackservice.workload.dto.WorkCalendarResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WorkloadService {

    private final TimeEntryRepository timeEntryRepository;

    private final ScheduleNormService scheduleNormService;

    private final TimetrackAccess timetrackAccess;

    private final ProjectDirectoryService projectDirectory;

    private PlatformTransactionManager transactionManager;

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public DailySummaryResponseDto dailySummary(UUID employeeId, LocalDate from, LocalDate to) {
        timetrackAccess.requireCanView(employeeId);
        Periods.requireRange(from, to);
        List<TimeEntry> entries = timeEntryRepository.findAllByEmployeeIdAndWorkDateBetween(employeeId, from, to);
        List<DailySummaryDayDto> days = new ArrayList<>();

        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            LocalDate current = date;
            long draft = 0;
            long submitted = 0;
            long approved = 0;
            long rejected = 0;

            for (TimeEntry entry : entries) {
                if (!current.equals(entry.getWorkDate()) || entry.getStatus() == TimeEntryStatus.VOIDED) {
                    continue;
                }

                int minutes = entry.getDurationMinutes();

                switch (entry.getStatus()) {
                    case DRAFT -> draft += minutes;
                    case SUBMITTED -> submitted += minutes;
                    case APPROVED -> approved += minutes;
                    case REJECTED -> rejected += minutes;
                    case VOIDED -> {
                    }
                }
            }

            days.add(DailySummaryDayDto.builder()
                    .date(current)
                    .draftMinutes(draft)
                    .submittedMinutes(submitted)
                    .approvedMinutes(approved)
                    .rejectedMinutes(rejected)
                    .totalMinutes(draft + submitted + approved + rejected)
                    .build());
        }

        return DailySummaryResponseDto.builder()
                .employeeId(employeeId)
                .periodStart(from)
                .periodEnd(to)
                .days(days)
                .build();
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public EmployeeWorkloadResponseDto weeklySummary(UUID employeeId, LocalDate weekStart) {
        timetrackAccess.requireCanView(employeeId);
        LocalDate weekEnd = weekStart == null ? null : weekStart.plusDays(6);
        Periods.requireWeek(weekStart, weekEnd);
        return workload(employeeId, weekStart, weekEnd);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public EmployeeWorkloadResponseDto workload(UUID employeeId, LocalDate periodStart, LocalDate periodEnd) {
        timetrackAccess.requireCanView(employeeId);
        Periods.requireOptionalRange(periodStart, periodEnd);
        return buildWorkload(employeeId, periodStart, periodEnd);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public WorkCalendarResponseDto workCalendar(UUID employeeId, LocalDate from, LocalDate to) {
        timetrackAccess.requireCanView(employeeId);
        Periods.requireRange(from, to);
        ScheduleNormService.NormCalculation norm = scheduleNormService.calculate(employeeId, from, to);

        List<WorkCalendarDayDto> days = norm.days().stream()
                .map(day -> WorkCalendarDayDto.builder()
                        .date(day.date())
                        .plannedMinutes(day.plannedMinutes())
                        .scheduleId(day.scheduleId())
                        .scheduleName(day.scheduleName())
                        .build())
                .toList();

        return WorkCalendarResponseDto.builder()
                .employeeId(employeeId)
                .periodStart(from)
                .periodEnd(to)
                .plannedMinutes(norm.plannedMinutes())
                .days(days)
                .build();
    }

    @PreAuthorize("isAuthenticated()")
    public ProjectTimeSummaryResponseDto projectSummary(UUID projectId, LocalDate periodStart, LocalDate periodEnd) {
        SummaryScope scope = summaryScope(projectId);
        Periods.requireOptionalRange(periodStart, periodEnd);

        return ReadTransactions.execute(
                transactionManager,
                () -> projectSummaryLocal(projectId, periodStart, periodEnd, scope)
        );
    }

    private ProjectTimeSummaryResponseDto projectSummaryLocal(
            UUID projectId,
            LocalDate periodStart,
            LocalDate periodEnd,
            SummaryScope scope
    ) {
        Map<UUID, long[]> byEmployee = new LinkedHashMap<>();
        long approved = 0;
        long pending = 0;
        long draft = 0;
        List<TimeEntry> entries = projectEntries(projectId, periodStart, periodEnd);
        LocalDate[] bounds = resolveBounds(periodStart, periodEnd, null, entries);

        for (TimeEntry entry : entries) {
            if (entry.getStatus() == TimeEntryStatus.VOIDED) {
                continue;
            }

            if (!scope.fullView() && (scope.visibleEmployeeIds() == null || !scope.visibleEmployeeIds().contains(entry.getEmployeeId()))) {
                continue;
            }

            if (!scope.includeDrafts() && (entry.getStatus() == TimeEntryStatus.DRAFT || entry.getStatus() == TimeEntryStatus.REJECTED)) {
                continue;
            }

            long[] buckets = byEmployee.computeIfAbsent(entry.getEmployeeId(), ignored -> new long[3]);
            int minutes = entry.getDurationMinutes();

            switch (entry.getStatus()) {
                case APPROVED -> {
                    buckets[0] += minutes;
                    approved += minutes;
                }
                case SUBMITTED -> {
                    buckets[1] += minutes;
                    pending += minutes;
                }
                case DRAFT, REJECTED -> {
                    buckets[2] += minutes;
                    draft += minutes;
                }
                case VOIDED -> {
                }
            }
        }

        List<ProjectEmployeeMinutesDto> employees = byEmployee.entrySet().stream()
                .map(entry -> ProjectEmployeeMinutesDto.builder()
                        .employeeId(entry.getKey())
                        .approvedMinutes(entry.getValue()[0])
                        .pendingMinutes(entry.getValue()[1])
                        .draftMinutes(entry.getValue()[2])
                        .build())
                .sorted(Comparator.comparing(ProjectEmployeeMinutesDto::getEmployeeId))
                .toList();

        return ProjectTimeSummaryResponseDto.builder()
                .projectId(projectId)
                .periodStart(bounds == null ? periodStart : bounds[0])
                .periodEnd(bounds == null ? periodEnd : bounds[1])
                .approvedMinutes(approved)
                .pendingMinutes(pending)
                .draftMinutes(draft)
                .employees(employees)
                .build();
    }

    @PreAuthorize("isAuthenticated()")
    public TeamWorkloadResponseDto teamWorkload(LocalDate periodStart, LocalDate periodEnd) {
        timetrackAccess.requireCanReviewQueue();
        Periods.requireOptionalRange(periodStart, periodEnd);

        final List<UUID> scopedEmployeeIds;
        if (timetrackAccess.isHrOrAdmin()) {
            scopedEmployeeIds = null;
        } else {
            UUID self = timetrackAccess.currentEmployeeId();
            scopedEmployeeIds = timetrackAccess.visibleEmployeeIds().stream()
                    .filter(employeeId -> !employeeId.equals(self))
                    .toList();
        }

        return ReadTransactions.execute(transactionManager, () -> {
            List<UUID> employeeIds = scopedEmployeeIds != null
                    ? scopedEmployeeIds
                    : employeeIds(periodStart, periodEnd);
            List<EmployeeWorkloadResponseDto> employees = buildTeamWorkloads(employeeIds, periodStart, periodEnd);

            LocalDate start = employees.stream()
                    .map(EmployeeWorkloadResponseDto::getPeriodStart)
                    .filter(Objects::nonNull)
                    .min(LocalDate::compareTo)
                    .orElse(null);
            LocalDate end = employees.stream()
                    .map(EmployeeWorkloadResponseDto::getPeriodEnd)
                    .filter(Objects::nonNull)
                    .max(LocalDate::compareTo)
                    .orElse(null);
            if (start == null || end == null) {
                LocalDate[] bounds = resolveBounds(periodStart, periodEnd, null, List.of());
                start = bounds == null ? periodStart : bounds[0];
                end = bounds == null ? periodEnd : bounds[1];
            }

            return TeamWorkloadResponseDto.builder()
                    .periodStart(start)
                    .periodEnd(end)
                    .employees(employees)
                    .build();
        });
    }

    private List<EmployeeWorkloadResponseDto> buildTeamWorkloads(
            List<UUID> employeeIds,
            LocalDate periodStart,
            LocalDate periodEnd
    ) {
        if (employeeIds.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<TimeEntry>> entriesByEmployee = new LinkedHashMap<>();
        for (UUID employeeId : employeeIds) {
            entriesByEmployee.put(employeeId, new ArrayList<>());
        }
        for (TimeEntry entry : teamEntries(employeeIds, periodStart, periodEnd)) {
            entriesByEmployee.computeIfAbsent(entry.getEmployeeId(), ignored -> new ArrayList<>()).add(entry);
        }
        Map<UUID, LocalDate> earliest = scheduleNormService.earliestAssignments(employeeIds);
        Map<UUID, LocalDate[]> boundsByEmployee = new LinkedHashMap<>();
        for (UUID employeeId : employeeIds) {
            boundsByEmployee.put(
                    employeeId,
                    resolveBounds(
                            periodStart,
                            periodEnd,
                            earliest.get(employeeId),
                            entriesByEmployee.getOrDefault(employeeId, List.of())
                    )
            );
        }
        Map<UUID, ScheduleNormService.NormCalculation> norms = scheduleNormService.calculateAll(boundsByEmployee);
        return employeeIds.stream()
                .map(employeeId -> toWorkload(
                        employeeId,
                        periodStart,
                        periodEnd,
                        entriesByEmployee.getOrDefault(employeeId, List.of()),
                        boundsByEmployee.get(employeeId),
                        norms.getOrDefault(employeeId, new ScheduleNormService.NormCalculation(0, List.of(), List.of()))
                ))
                .toList();
    }

    private EmployeeWorkloadResponseDto buildWorkload(UUID employeeId, LocalDate periodStart, LocalDate periodEnd) {
        List<TimeEntry> entries = employeeEntries(employeeId, periodStart, periodEnd);
        LocalDate[] bounds = resolveBounds(
                periodStart,
                periodEnd,
                scheduleNormService.earliestAssignment(employeeId),
                entries
        );
        ScheduleNormService.NormCalculation norm = bounds == null
                ? new ScheduleNormService.NormCalculation(0, List.of(), List.of())
                : scheduleNormService.calculate(employeeId, bounds[0], bounds[1]);
        return toWorkload(employeeId, periodStart, periodEnd, entries, bounds, norm);
    }

    private EmployeeWorkloadResponseDto toWorkload(
            UUID employeeId,
            LocalDate periodStart,
            LocalDate periodEnd,
            List<TimeEntry> entries,
            LocalDate[] bounds,
            ScheduleNormService.NormCalculation norm
    ) {
        long approved = 0;
        long pending = 0;
        long draft = 0;
        Map<UUID, Long> approvedByProject = new LinkedHashMap<>();

        for (TimeEntry entry : entries) {
            if (entry.getStatus() == TimeEntryStatus.VOIDED) {
                continue;
            }

            int minutes = entry.getDurationMinutes();

            switch (entry.getStatus()) {
                case APPROVED -> {
                    approved += minutes;
                    approvedByProject.merge(entry.getProjectId(), (long) minutes, Long::sum);
                }
                case SUBMITTED -> pending += minutes;
                case DRAFT, REJECTED -> draft += minutes;
                case VOIDED -> {
                }
            }
        }

        List<ProjectMinutesDto> projects = approvedByProject.entrySet().stream()
                .map(entry -> ProjectMinutesDto.builder()
                        .projectId(entry.getKey())
                        .approvedMinutes(entry.getValue())
                        .build())
                .toList();

        return EmployeeWorkloadResponseDto.builder()
                .employeeId(employeeId)
                .periodStart(bounds == null ? periodStart : bounds[0])
                .periodEnd(bounds == null ? periodEnd : bounds[1])
                .plannedMinutes(norm.plannedMinutes())
                .approvedMinutes(approved)
                .pendingMinutes(pending)
                .draftMinutes(draft)
                .projects(projects)
                .build();
    }

    private List<TimeEntry> teamEntries(List<UUID> employeeIds, LocalDate periodStart, LocalDate periodEnd) {
        if (employeeIds.isEmpty()) {
            return List.of();
        }
        if (periodStart != null && periodEnd != null) {
            return timeEntryRepository.findAllByEmployeeIdInAndWorkDateBetween(employeeIds, periodStart, periodEnd);
        }
        if (periodStart != null) {
            return timeEntryRepository.findAllByEmployeeIdInAndWorkDateGreaterThanEqual(employeeIds, periodStart);
        }
        if (periodEnd != null) {
            return timeEntryRepository.findAllByEmployeeIdInAndWorkDateLessThanEqual(employeeIds, periodEnd);
        }
        return timeEntryRepository.findAllByEmployeeIdIn(employeeIds);
    }

    private LocalDate[] resolveBounds(
            LocalDate periodStart,
            LocalDate periodEnd,
            LocalDate scheduleFrom,
            List<TimeEntry> entries
    ) {
        LocalDate dataMin = entries.stream().map(TimeEntry::getWorkDate).min(LocalDate::compareTo).orElse(null);
        LocalDate dataMax = entries.stream().map(TimeEntry::getWorkDate).max(LocalDate::compareTo).orElse(null);
        return Periods.workloadRange(periodStart, periodEnd, scheduleFrom, dataMin, dataMax, LocalDate.now());
    }

    private List<TimeEntry> employeeEntries(UUID employeeId, LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart != null && periodEnd != null) {
            return timeEntryRepository.findAllByEmployeeIdAndWorkDateBetween(employeeId, periodStart, periodEnd);
        }
        if (periodStart != null) {
            return timeEntryRepository.findAllByEmployeeIdAndWorkDateGreaterThanEqual(employeeId, periodStart);
        }
        if (periodEnd != null) {
            return timeEntryRepository.findAllByEmployeeIdAndWorkDateLessThanEqual(employeeId, periodEnd);
        }
        return timeEntryRepository.findAllByEmployeeId(employeeId);
    }

    private List<TimeEntry> projectEntries(UUID projectId, LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart != null && periodEnd != null) {
            return timeEntryRepository.findAllByProjectIdAndWorkDateBetween(projectId, periodStart, periodEnd);
        }
        if (periodStart != null) {
            return timeEntryRepository.findAllByProjectIdAndWorkDateGreaterThanEqual(projectId, periodStart);
        }
        if (periodEnd != null) {
            return timeEntryRepository.findAllByProjectIdAndWorkDateLessThanEqual(projectId, periodEnd);
        }
        return timeEntryRepository.findAllByProjectId(projectId);
    }

    private List<UUID> employeeIds(LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart != null && periodEnd != null) {
            return timeEntryRepository.findDistinctEmployeeIdsByWorkDateBetween(periodStart, periodEnd);
        }
        if (periodStart != null) {
            return timeEntryRepository.findDistinctEmployeeIdsFrom(periodStart);
        }
        if (periodEnd != null) {
            return timeEntryRepository.findDistinctEmployeeIdsUntil(periodEnd);
        }
        return timeEntryRepository.findDistinctEmployeeIds();
    }

    private SummaryScope summaryScope(UUID projectId) {
        if (timetrackAccess.isHrOrAdmin()) {
            return new SummaryScope(true, true, null);
        }

        UUID self = timetrackAccess.currentEmployeeId();

        if (projectDirectory.managesProject(projectId, self)) {
            return new SummaryScope(true, true, null);
        }

        if (timetrackAccess.isManager()) {
            Set<UUID> visible = new HashSet<>(timetrackAccess.visibleEmployeeIds());
            visible.retainAll(new HashSet<>(projectDirectory.memberIds(projectId)));
            visible.remove(self);

            if (!visible.isEmpty()) {
                return new SummaryScope(false, false, visible);
            }
        }

        throw new AccessDeniedException("Сводка по проекту доступна руководителю проекта, HR, администратору или руководителю участников");
    }

    private record SummaryScope(boolean fullView, boolean includeDrafts, Set<UUID> visibleEmployeeIds) {
    }
}
