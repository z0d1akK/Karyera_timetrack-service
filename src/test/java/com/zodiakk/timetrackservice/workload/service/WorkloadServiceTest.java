package com.zodiakk.timetrackservice.workload.service;

import com.zodiakk.timetrackservice.common.enums.TimeEntryStatus;
import com.zodiakk.timetrackservice.integration.project.service.ProjectDirectoryService;
import com.zodiakk.timetrackservice.schedule.service.ScheduleNormService;
import com.zodiakk.timetrackservice.security.access.TimetrackAccess;
import com.zodiakk.timetrackservice.timeentry.entity.TimeEntry;
import com.zodiakk.timetrackservice.timeentry.repository.TimeEntryRepository;
import com.zodiakk.timetrackservice.workload.dto.ProjectTimeSummaryResponseDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkloadServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final LocalDate FROM = LocalDate.of(2026, 10, 19);
    private static final LocalDate TO = LocalDate.of(2026, 10, 25);

    @Mock
    private TimeEntryRepository timeEntryRepository;

    @Mock
    private ScheduleNormService scheduleNormService;

    @Mock
    private TimetrackAccess timetrackAccess;

    @Mock
    private ProjectDirectoryService projectDirectory;

    @InjectMocks
    private WorkloadService workloadService;

    @Test
    void hrSeesDrafts() {
        when(timetrackAccess.isHrOrAdmin()).thenReturn(true);
        when(timeEntryRepository.findAllByProjectIdAndWorkDateBetween(PROJECT_ID, FROM, TO))
                .thenReturn(List.of(entry(UUID.randomUUID(), TimeEntryStatus.DRAFT, 60), entry(UUID.randomUUID(), TimeEntryStatus.VOIDED, 15)));

        ProjectTimeSummaryResponseDto summary = workloadService.projectSummary(PROJECT_ID, FROM, TO);

        assertEquals(60, summary.getDraftMinutes());
        assertEquals(0, summary.getApprovedMinutes());
    }

    @Test
    void projectManagerSeesEveryStatus() {
        UUID managerId = UUID.randomUUID();
        when(timetrackAccess.isHrOrAdmin()).thenReturn(false);
        when(timetrackAccess.currentEmployeeId()).thenReturn(managerId);
        when(projectDirectory.managesProject(PROJECT_ID, managerId)).thenReturn(true);
        when(timeEntryRepository.findAllByProjectIdAndWorkDateBetween(PROJECT_ID, FROM, TO))
                .thenReturn(List.of(
                        entry(UUID.randomUUID(), TimeEntryStatus.APPROVED, 40),
                        entry(UUID.randomUUID(), TimeEntryStatus.SUBMITTED, 20)
                ));

        ProjectTimeSummaryResponseDto summary = workloadService.projectSummary(PROJECT_ID, FROM, TO);

        assertEquals(40, summary.getApprovedMinutes());
        assertEquals(20, summary.getPendingMinutes());
    }

    @Test
    void lineManagerSeesOnlySubordinateSubmittedTime() {
        UUID managerId = UUID.randomUUID();
        UUID subordinateId = UUID.randomUUID();
        when(timetrackAccess.isHrOrAdmin()).thenReturn(false);
        when(timetrackAccess.currentEmployeeId()).thenReturn(managerId);
        when(projectDirectory.managesProject(PROJECT_ID, managerId)).thenReturn(false);
        when(timetrackAccess.isManager()).thenReturn(true);
        when(timetrackAccess.visibleEmployeeIds()).thenReturn(Set.of(managerId, subordinateId));
        when(projectDirectory.memberIds(PROJECT_ID)).thenReturn(List.of(subordinateId));
        when(timeEntryRepository.findAllByProjectIdAndWorkDateBetween(PROJECT_ID, FROM, TO))
                .thenReturn(List.of(
                        entry(subordinateId, TimeEntryStatus.SUBMITTED, 30),
                        entry(subordinateId, TimeEntryStatus.DRAFT, 90),
                        entry(UUID.randomUUID(), TimeEntryStatus.APPROVED, 100)
                ));

        ProjectTimeSummaryResponseDto summary = workloadService.projectSummary(PROJECT_ID, FROM, TO);

        assertEquals(30, summary.getPendingMinutes());
        assertEquals(0, summary.getDraftMinutes());
        assertEquals(0, summary.getApprovedMinutes());
    }

    @Test
    void openEndedPeriodLoadsUntilEndDate() {
        when(timetrackAccess.isHrOrAdmin()).thenReturn(true);
        when(timeEntryRepository.findAllByProjectIdAndWorkDateLessThanEqual(PROJECT_ID, TO))
                .thenReturn(List.of(entry(UUID.randomUUID(), TimeEntryStatus.APPROVED, 45)));

        ProjectTimeSummaryResponseDto summary = workloadService.projectSummary(PROJECT_ID, null, TO);

        assertEquals(45, summary.getApprovedMinutes());
    }

    @Test
    void managerWithoutProjectSubordinatesIsDenied() {
        UUID managerId = UUID.randomUUID();
        when(timetrackAccess.isHrOrAdmin()).thenReturn(false);
        when(timetrackAccess.currentEmployeeId()).thenReturn(managerId);
        when(projectDirectory.managesProject(PROJECT_ID, managerId)).thenReturn(false);
        when(timetrackAccess.isManager()).thenReturn(true);
        when(timetrackAccess.visibleEmployeeIds()).thenReturn(Set.of(managerId));
        when(projectDirectory.memberIds(PROJECT_ID)).thenReturn(List.of(UUID.randomUUID()));

        assertThrows(AccessDeniedException.class, () -> workloadService.projectSummary(PROJECT_ID, FROM, TO));
    }

    private static TimeEntry entry(UUID employeeId, TimeEntryStatus status, int minutes) {
        return TimeEntry.builder()
                .employeeId(employeeId)
                .projectId(PROJECT_ID)
                .workDate(FROM)
                .durationMinutes(minutes)
                .status(status)
                .build();
    }
}
