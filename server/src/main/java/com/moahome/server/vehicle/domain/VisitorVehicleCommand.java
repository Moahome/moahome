package com.moahome.server.vehicle.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import com.moahome.server.vehicle.exception.VehicleException;

/** 번호·메모 원문 없이 재시도 지문과 기간 변경 전후·처리 정보를 기록합니다. */
@Getter
@Entity
@Table(name = "visitor_vehicle_commands")
public class VisitorVehicleCommand {
	@Id
	private UUID id;

	@Column(name = "property_id", nullable = false)
	private UUID propertyId;

	@Column(name = "vehicle_id", nullable = false)
	private UUID vehicleId;

	@Column(name = "actor_id", nullable = false)
	private UUID actorId;

	@Column(nullable = false, length = 10)
	private String action;

	@Column(nullable = false, length = 64)
	private String fingerprint;

	@Column(name = "applied_revision", nullable = false)
	private long appliedRevision;

	@Column(name = "previous_start_date")
	private LocalDate previousStartDate;

	@Column(name = "previous_allowed_days")
	private Integer previousAllowedDays;

	@Column(name = "applied_start_date", nullable = false)
	private LocalDate appliedStartDate;

	@Column(name = "applied_allowed_days", nullable = false)
	private int appliedAllowedDays;

	@Column(name = "created_at", nullable = false, columnDefinition = "timestamptz")
	private OffsetDateTime createdAt;

	protected VisitorVehicleCommand() {
	}

	public VisitorVehicleCommand(UUID id, UUID actor, String action, String fingerprint, VisitorVehicle vehicle,
	    VisitPeriod previous, OffsetDateTime at) {
		this.id = id;
		propertyId = vehicle.getPropertyId();
		vehicleId = vehicle.getId();
		actorId = actor;
		this.action = action;
		this.fingerprint = fingerprint;
		appliedRevision = vehicle.getRevision();
		previousStartDate = previous == null ? null : previous.startDate();
		previousAllowedDays = previous == null ? null : previous.allowedDays();
		appliedStartDate = vehicle.getStartDate();
		appliedAllowedDays = vehicle.getAllowedDays();
		createdAt = at;
	}

	/** 같은 키를 다른 사용자·원본·종류·본문에 쓰면 기존 성공으로 오인하지 않게 거부합니다. */
	public void requireSame(UUID actor, UUID property, UUID vehicle, String action, String fingerprint) {
		if (!actorId.equals(actor) || !propertyId.equals(property) || !vehicleId.equals(vehicle)
		    || !this.action.equals(action) || !this.fingerprint.equals(fingerprint)) {
			throw VehicleException.conflict("VEHICLE_REQUEST_CONFLICT");
		}
	}
}
