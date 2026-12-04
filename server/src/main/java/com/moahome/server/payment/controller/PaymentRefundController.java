package com.moahome.server.payment.controller;

import java.time.LocalDate;
import java.util.*;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import com.moahome.server.auth.domain.AuthPrincipal;
import com.moahome.server.payment.dto.*;
import com.moahome.server.payment.service.PaymentRefundService;

@RestController
@RequestMapping("/api/properties/{propertyId}/payments/refunds")
public class PaymentRefundController {
	private final PaymentRefundService service;
	public PaymentRefundController(PaymentRefundService service) {
		this.service = service;
	}

	@GetMapping("/candidates")
	public ResponseEntity<List<PaymentRefundResponse.Candidate>> candidates(@AuthenticationPrincipal AuthPrincipal user,
		@PathVariable UUID propertyId, @RequestParam LocalDate date) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
			.body(service.candidates(UUID.fromString(user.userId()), propertyId, date));
	}

	@PostMapping("/match")
	public ResponseEntity<PaymentRefundResponse.Match> match(@AuthenticationPrincipal AuthPrincipal user,
		@PathVariable UUID propertyId, @Valid @RequestBody PaymentRefundRequests.Match request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
			.body(service.match(UUID.fromString(user.userId()), propertyId, request));
	}

	@PostMapping("/automatic")
	public ResponseEntity<PaymentRefundResponse.Saved> automatic(@AuthenticationPrincipal AuthPrincipal user,
		@PathVariable UUID propertyId, @Valid @RequestBody PaymentRefundRequests.Create request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
			.body(service.confirmAutomatic(UUID.fromString(user.userId()), propertyId, request));
	}

	@PostMapping
	public ResponseEntity<PaymentRefundResponse.Saved> confirm(@AuthenticationPrincipal AuthPrincipal user,
		@PathVariable UUID propertyId, @Valid @RequestBody PaymentRefundRequests.Create request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
			.body(service.confirm(UUID.fromString(user.userId()), propertyId, request));
	}

	@PostMapping("/{id}/cancel")
	public ResponseEntity<PaymentRefundResponse.Saved> cancel(@AuthenticationPrincipal AuthPrincipal user,
		@PathVariable UUID propertyId, @PathVariable UUID id) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
			.body(service.cancel(UUID.fromString(user.userId()), propertyId, id));
	}
}
