package com.zodiakk.timetrackservice.integration.project.dto;

import java.util.List;
import java.util.UUID;

public record ProjectMemberIdsDto(List<UUID> employeeIds) {
}
