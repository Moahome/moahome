package com.moahome.server.closing.controller;

import java.util.UUID;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.moahome.server.auth.domain.AuthPrincipal;
import com.moahome.server.closing.dto.MonthlySettlementClosing;
import com.moahome.server.closing.dto.MonthlySettlementResponse;
import com.moahome.server.closing.service.MonthlySettlementClosingService;

@Tag(name = "월별 정산")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/properties/{propertyId}/closing/monthly")
public class MonthlySettlementController {
	private final MonthlySettlementClosingService service;

	public MonthlySettlementController(MonthlySettlementClosingService service) {
		this.service = service;
	}

	@GetMapping
	public ResponseEntity<MonthlySettlementResponse> get(@AuthenticationPrincipal AuthPrincipal user,
		@PathVariable UUID propertyId, @RequestParam(required = false) String month,
		@RequestParam(required = false) Integer reportRevision) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
			.body(service.get(UUID.fromString(user.userId()), propertyId, month, reportRevision));
	}

	@PostMapping("/{month}/actions")
	public ResponseEntity<MonthlySettlementClosing.Result> change(@AuthenticationPrincipal AuthPrincipal user,
	    @PathVariable UUID propertyId, @PathVariable String month, @Valid @RequestBody MonthlySettlementClosing.Request request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
		    .body(service.change(UUID.fromString(user.userId()), propertyId, month, request));
	}
}
