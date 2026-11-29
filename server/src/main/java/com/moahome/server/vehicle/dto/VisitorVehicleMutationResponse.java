package com.moahome.server.vehicle.dto;

import java.util.UUID;

public record VisitorVehicleMutationResponse(UUID requestId, long appliedRevision, boolean replayed,
    VisitorVehicleResponse vehicle) {
}
