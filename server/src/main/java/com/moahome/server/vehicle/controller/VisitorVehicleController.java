package com.moahome.server.vehicle.controller;

import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import com.moahome.server.auth.domain.AuthPrincipal;
import com.moahome.server.vehicle.domain.VisitStatus;
import com.moahome.server.vehicle.dto.*;
import com.moahome.server.vehicle.service.VisitorVehicleService;

@RestController
@RequestMapping("/api/properties/{propertyId}/visitor-vehicles")
@Tag(name = "방문 차량", description = "관리소장·동대표의 기간 방문 등록")
@SecurityRequirement(name = "bearerAuth")
public class VisitorVehicleController {
	private final VisitorVehicleService service;

	public VisitorVehicleController(VisitorVehicleService service) {
		this.service = service;
	}

	/** 날짜 기준 상태·권한을 서버에서 판정하고 차량 자료를 캐시에 남기지 않습니다. */
	@GetMapping
	public ResponseEntity<VisitorVehicleListResponse> list(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @RequestParam(required = false) UUID unitId,
	    @RequestParam(required = false) VisitStatus status, @RequestParam(defaultValue = "0") int page,
	    @RequestParam(defaultValue = "20") int size) {
		return ok(service.list(UUID.fromString(principal.userId()), propertyId, unitId, status, page, size));
	}

	@GetMapping("/{vehicleId}")
	public ResponseEntity<VisitorVehicleResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @PathVariable UUID vehicleId) {
		return ok(service.get(UUID.fromString(principal.userId()), propertyId, vehicleId));
	}

	@PostMapping
	public ResponseEntity<VisitorVehicleMutationResponse> register(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @Valid @RequestBody VisitorVehicleRequests.Save request) {
		return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
		    .body(service.register(UUID.fromString(principal.userId()), propertyId, request));
	}

	@PutMapping("/{vehicleId}")
	public ResponseEntity<VisitorVehicleMutationResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @PathVariable UUID vehicleId,
	    @Valid @RequestBody VisitorVehicleRequests.Save request) {
		return ok(service.update(UUID.fromString(principal.userId()), propertyId, vehicleId, request));
	}

	@PostMapping("/{vehicleId}/extend")
	public ResponseEntity<VisitorVehicleMutationResponse> extend(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @PathVariable UUID vehicleId,
	    @Valid @RequestBody VisitorVehicleRequests.Extend request) {
		return ok(service.extend(UUID.fromString(principal.userId()), propertyId, vehicleId, request));
	}

	@PostMapping("/{vehicleId}/release")
	public ResponseEntity<VisitorVehicleMutationResponse> release(@AuthenticationPrincipal AuthPrincipal principal,
	    @PathVariable UUID propertyId, @PathVariable UUID vehicleId,
	    @Valid @RequestBody VehicleRequests.Release request) {
		return ok(service.release(UUID.fromString(principal.userId()), propertyId, vehicleId, request));
	}

	private <T> ResponseEntity<T> ok(T body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}
}
