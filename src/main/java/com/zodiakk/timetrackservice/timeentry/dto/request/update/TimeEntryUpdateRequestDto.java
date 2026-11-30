package com.zodiakk.timetrackservice.timeentry.dto.request.update;

import com.zodiakk.timetrackservice.common.enums.*;
import com.zodiakk.timetrackservice.common.validation.ValidationMessages;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.time.*;
import java.util.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TimeEntryUpdateRequestDto {

    @Schema(description = "Project id")
    private UUID projectId;

    @Schema(description = "Task id")
    private UUID taskId;

    @Schema(description = "Project assignment id")
    private UUID projectAssignmentId;

    @Schema(description = "Work date")
    private LocalDate workDate;

    @Schema(description = "Duration minutes")
    private Integer durationMinutes;

    @Schema(description = "Description")
    private String description;

    @Schema(description = "Status")
    private TimeEntryStatus status;

    @Schema(description = "Timesheet id")
    private UUID timesheetId;

    @Schema(description = "Expected row version")
    @NotNull(message = ValidationMessages.EXPECTED_VERSION_REQUIRED)
    private Long expectedVersion;
}
