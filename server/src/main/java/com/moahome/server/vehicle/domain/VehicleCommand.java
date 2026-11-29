package com.moahome.server.vehicle.domain;

import java.time.OffsetDateTime;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import com.moahome.server.vehicle.exception.VehicleException;

/** 원문 스냅샷 없이 재시도 식별과 처리자·작업·적용 버전을 보존합니다. */
@Getter
@Entity
@Table(name = "resident_vehicle_commands")
public class VehicleCommand {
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

	@Column(name = "created_at", nullable = false, columnDefinition = "timestamptz")
	private OffsetDateTime createdAt;

	protected VehicleCommand() {
	}

	public VehicleCommand(UUID id, UUID actor, String action, String fingerprint, ResidentVehicle vehicle,
	    OffsetDateTime at) {
		this.id = id;
		propertyId = vehicle.getPropertyId();
		vehicleId = vehicle.getId();
		actorId = actor;
		this.action = action;
		this.fingerprint = fingerprint;
		appliedRevision = vehicle.getRevision();
		createdAt = at;
	}

	/** 작업 키를 다른 대상·본문·사용자에 재사용하면 기존 결과를 잘못 성공으로 돌려주지 않습니다. */
	public void requireSame(UUID actor, UUID property, UUID vehicle, String action, String fingerprint) {
		if (!actorId.equals(actor) || !propertyId.equals(property) || !vehicleId.equals(vehicle)
		    || !this.action.equals(action) || !this.fingerprint.equals(fingerprint)) {
			throw VehicleException.conflict("VEHICLE_REQUEST_CONFLICT");
		}
	}
}
