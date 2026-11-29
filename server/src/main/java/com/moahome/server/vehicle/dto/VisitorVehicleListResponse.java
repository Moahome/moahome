package com.moahome.server.vehicle.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record VisitorVehicleListResponse(List<VisitorVehicleResponse> items, int page, int size, long totalElements,
    int totalPages, OffsetDateTime generatedAt) {
}
