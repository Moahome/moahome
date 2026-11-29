package com.moahome.server.vehicle.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import com.moahome.server.vehicle.domain.VisitStatus;

public record VisitorVehicleResponse(UUID id, String plateNumber, UUID unitId, UUID buildingId, String buildingName,
    String unitNumber, boolean needsReview, String model, String color, String memo, LocalDate startDate,
    int allowedDays, LocalDate endDate, OffsetDateTime startsAt, OffsetDateTime expiresAt, VisitStatus status,
    long revision, OffsetDateTime createdAt, OffsetDateTime updatedAt, OffsetDateTime releasedAt,
    OffsetDateTime generatedAt) {
	@Override
	public String toString() {
		return "VisitorVehicleResponse[REDACTED]";
	}
}
