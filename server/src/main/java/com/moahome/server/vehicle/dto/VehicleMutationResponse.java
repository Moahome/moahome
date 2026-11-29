package com.moahome.server.vehicle.dto;

import java.util.UUID;

/** 재시도 시 원래 적용 버전과 현재 조회 버전을 구분합니다. */
public record VehicleMutationResponse(UUID requestId, long appliedRevision, boolean replayed, VehicleResponse vehicle) {
}
