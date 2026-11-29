package com.moahome.server.vehicle.dto;

import java.time.OffsetDateTime;
import java.util.UUID;
import com.moahome.server.vehicle.domain.ResidentVehicle.Status;

public record VehicleResponse(UUID id, String plateNumber, UUID unitId, UUID buildingId, String buildingName,
    String unitNumber, UUID residentId, String residentName, boolean needsReview, String model, String color,
    String memo, Status status, long revision, OffsetDateTime createdAt, OffsetDateTime updatedAt,
    OffsetDateTime releasedAt) {
	@Override
	public String toString() {
		return "VehicleResponse[REDACTED]";
	}
}
