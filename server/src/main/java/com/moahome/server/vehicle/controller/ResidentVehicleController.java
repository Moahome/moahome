package com.moahome.server.vehicle.controller;

import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import com.moahome.server.auth.domain.AuthPrincipal;
import com.moahome.server.vehicle.domain.ResidentVehicle.Status;
import com.moahome.server.vehicle.dto.*;
import com.moahome.server.vehicle.service.ResidentVehicleService;

@RestController
@RequestMapping("/api/properties/{propertyId}/resident-vehicles")
@Tag(name = "주민 차량", description = "관리소장·동대표의 주민 차량 관리")
@SecurityRequirement(name = "bearerAuth")
public class ResidentVehicleController {
	private final ResidentVehicleService service;

	public ResidentVehicleController(ResidentVehicleService service) {
		this.service = service;
	}

	/** 차량 원문은 관리자에게만 제공하며 브라우저·공유 캐시에 저장하지 않습니다. */
	@GetMapping
	public ResponseEntity<VehicleListResponse> list(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @RequestParam(required = false) UUID unitId,
	    @RequestParam(defaultValue = "ACTIVE") Status status, @RequestParam(defaultValue = "0") int page,
	    @RequestParam(defaultValue = "20") int size) {
		return ok(service.list(UUID.fromString(principal.userId()), propertyId, unitId, status, page, size));
	}

	@GetMapping("/{vehicleId}")
	public ResponseEntity<VehicleResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @PathVariable UUID vehicleId) {
		return ok(service.get(UUID.fromString(principal.userId()), propertyId, vehicleId));
	}

	@PostMapping
	public ResponseEntity<VehicleMutationResponse> register(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @Valid @RequestBody VehicleRequests.Save request) {
		return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
		    .body(service.register(UUID.fromString(principal.userId()), propertyId, request));
	}

	@PutMapping("/{vehicleId}")
	public ResponseEntity<VehicleMutationResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @PathVariable UUID vehicleId, @Valid @RequestBody VehicleRequests.Save request) {
		return ok(service.update(UUID.fromString(principal.userId()), propertyId, vehicleId, request));
	}

	@PostMapping("/{vehicleId}/release")
	public ResponseEntity<VehicleMutationResponse> release(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @PathVariable UUID vehicleId,
	    @Valid @RequestBody VehicleRequests.Release request) {
		return ok(service.release(UUID.fromString(principal.userId()), propertyId, vehicleId, request));
	}

	private <T> ResponseEntity<T> ok(T body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}
}
