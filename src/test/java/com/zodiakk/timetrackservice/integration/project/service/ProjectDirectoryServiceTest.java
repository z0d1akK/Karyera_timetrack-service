package com.zodiakk.timetrackservice.integration.project.service;

import com.zodiakk.timetrackservice.common.exception.ConflictException;
import com.zodiakk.timetrackservice.integration.exception.UpstreamUnavailableException;
import com.zodiakk.timetrackservice.integration.project.client.ProjectInternalClient;
import com.zodiakk.timetrackservice.integration.project.dto.ProjectManagesDto;
import com.zodiakk.timetrackservice.integration.project.dto.ProjectMemberIdsDto;
import com.zodiakk.timetrackservice.integration.project.dto.WorkEligibilityDto;
import feign.FeignException;
import feign.Request;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectDirectoryServiceTest {

    @Mock
    private ProjectInternalClient projectInternalClient;

    @InjectMocks
    private ProjectDirectoryService service;

    @Test
    void requireEligibleReturnsAssignment() {
        UUID projectId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 10, 19);
        UUID assignmentId = UUID.randomUUID();
        when(projectInternalClient.getWorkEligibility(projectId, employeeId, taskId, date))
                .thenReturn(new WorkEligibilityDto(
                        true, projectId, taskId, employeeId, date, assignmentId, true, true, true, false, null
                ));

        assertEquals(assignmentId, service.requireEligible(projectId, taskId, employeeId, date).projectAssignmentId());
    }

    @Test
    void ineligibleBecomesConflict() {
        UUID projectId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 10, 19);
        when(projectInternalClient.getWorkEligibility(projectId, employeeId, taskId, date))
                .thenReturn(new WorkEligibilityDto(
                        false, projectId, taskId, employeeId, date, null, false, true, false, false, "TASK_ARCHIVED"
                ));

        assertThrows(ConflictException.class, () -> service.requireEligible(projectId, taskId, employeeId, date));
    }

    @Test
    void unavailableProjectBecomes503() {
        when(projectInternalClient.getWorkEligibility(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new FeignException.ServiceUnavailable(
                        "down",
                        Request.create(Request.HttpMethod.GET, "/", Map.of(), null, StandardCharsets.UTF_8, null),
                        null,
                        Map.of()
                ));

        assertThrows(
                UpstreamUnavailableException.class,
                () -> service.requireEligible(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), LocalDate.now())
        );
    }

    @Test
    void managesProjectReadsTheFlag() {
        UUID projectId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        when(projectInternalClient.manages(projectId, employeeId)).thenReturn(new ProjectManagesDto(true));

        assertTrue(service.managesProject(projectId, employeeId));
    }

    @Test
    void missingManagerFlagIsNotAManager() {
        when(projectInternalClient.manages(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(null);

        assertFalse(service.managesProject(UUID.randomUUID(), UUID.randomUUID()));
    }

    @Test
    void managerLookupFailureBecomesUnavailable() {
        when(projectInternalClient.manages(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(unavailable());

        assertThrows(UpstreamUnavailableException.class, () -> service.managesProject(UUID.randomUUID(), UUID.randomUUID()));
    }

    @Test
    void memberIdsReadsTheList() {
        UUID projectId = UUID.randomUUID();
        UUID employeeId = UUID.randomUUID();
        when(projectInternalClient.memberIds(projectId)).thenReturn(new ProjectMemberIdsDto(List.of(employeeId)));

        assertEquals(List.of(employeeId), service.memberIds(projectId));
    }

    @Test
    void missingMembersAreEmpty() {
        when(projectInternalClient.memberIds(org.mockito.ArgumentMatchers.any())).thenReturn(new ProjectMemberIdsDto(null));

        assertEquals(List.of(), service.memberIds(UUID.randomUUID()));
    }

    @Test
    void memberLookupFailureBecomesUnavailable() {
        when(projectInternalClient.memberIds(org.mockito.ArgumentMatchers.any())).thenThrow(unavailable());

        assertThrows(UpstreamUnavailableException.class, () -> service.memberIds(UUID.randomUUID()));
    }

    private static FeignException unavailable() {
        return new FeignException.ServiceUnavailable(
                "down",
                Request.create(Request.HttpMethod.GET, "/", Map.of(), null, StandardCharsets.UTF_8, null),
                null,
                Map.of()
        );
    }
}
