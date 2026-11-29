package com.moahome.server.vehicle.domain;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import com.moahome.server.vehicle.exception.VehicleException;

@Getter
@Entity
@Table(name = "resident_vehicles")
public class ResidentVehicle {

	public enum Status {
		ACTIVE, RELEASED
	}

	@Id
	private UUID id;

	@Column(name = "property_id", nullable = false)
	private UUID propertyId;

	@Column(name = "unit_id", nullable = false)
	private UUID unitId;

	@Column(name = "unit_resident_id")
	private UUID unitResidentId;

	@Column(name = "plate_encrypted", nullable = false, columnDefinition = "text")
	private String plateEncrypted;

	@Column(name = "plate_hmac", nullable = false, length = 64)
	private String plateHmac;

	@Column(length = 50)
	private String model;

	@Column(length = 30)
	private String color;

	@Column(name = "memo_encrypted", columnDefinition = "text")
	private String memoEncrypted;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Status status;

	@Column(nullable = false)
	private long revision;

	@Column(name = "created_at", nullable = false, columnDefinition = "timestamptz")
	private OffsetDateTime createdAt;

	@Column(name = "updated_at", nullable = false, columnDefinition = "timestamptz")
	private OffsetDateTime updatedAt;

	@Column(name = "released_at", columnDefinition = "timestamptz")
	private OffsetDateTime releasedAt;

	@Column(name = "created_by", nullable = false)
	private UUID createdBy;

	@Column(name = "updated_by", nullable = false)
	private UUID updatedBy;

	protected ResidentVehicle() {
	}

	/** 작업 ID를 등록 ID로 사용해 등록 응답을 잃어도 같은 ID로 결과를 조회합니다. */
	public static ResidentVehicle register(UUID id, UUID property, UUID unit, UUID relation, String plate, String hash,
	    VehicleDetails details, String memo, UUID actor, OffsetDateTime at) {
		var vehicle = new ResidentVehicle();
		vehicle.id = Objects.requireNonNull(id);
		vehicle.propertyId = Objects.requireNonNull(property);
		vehicle.apply(unit, relation, plate, hash, details, memo, actor, at);
		vehicle.status = Status.ACTIVE;
		vehicle.revision = 1;
		vehicle.createdBy = actor;
		vehicle.createdAt = at;
		return vehicle;
	}

	/** 해제된 등록과 오래된 화면의 정정은 거부하고 하나의 버전으로 전체 정보를 바꿉니다. */
	public void revise(long expected, UUID unit, UUID relation, String plate, String hash, VehicleDetails details,
	    String memo, UUID actor, OffsetDateTime at) {
		requireEditable(expected);
		apply(unit, relation, plate, hash, details, memo, actor, at);
		revision++;
	}

	/** 등록 해제는 이력을 보존하며 늦은 정정으로 다시 활성화할 수 없습니다. */
	public void release(long expected, UUID actor, OffsetDateTime at) {
		requireEditable(expected);
		Objects.requireNonNull(actor);
		requireTime(at);
		status = Status.RELEASED;
		releasedAt = at;
		updatedAt = at;
		updatedBy = actor;
		revision++;
	}

	private void requireEditable(long expected) {
		if (status != Status.ACTIVE) {
			throw VehicleException.conflict("VEHICLE_RELEASED");
		}
		if (revision != expected) {
			throw VehicleException.conflict("VEHICLE_VERSION_CONFLICT");
		}
	}

	/** 보호된 번호·메모만 저장하고 선택 주민은 당시 세대 관계 ID로 유지합니다. */
	private void apply(UUID unit, UUID relation, String plate, String hash, VehicleDetails details, String memo,
	    UUID actor, OffsetDateTime at) {
		Objects.requireNonNull(actor);
		Objects.requireNonNull(plate);
		Objects.requireNonNull(hash);
		requireTime(at);
		if (!details.unitId().equals(unit) || plate.isBlank() || !hash.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("Invalid protected vehicle details");
		}
		unitId = unit;
		unitResidentId = relation;
		plateEncrypted = plate;
		plateHmac = hash;
		model = details.model();
		color = details.color();
		memoEncrypted = memo;
		updatedBy = actor;
		updatedAt = at;
	}

	/** 잘못된 처리 시각은 상태를 바꾸기 전에 거부해 생성 이전의 해제 기록을 남기지 않습니다. */
	private void requireTime(OffsetDateTime at) {
		Objects.requireNonNull(at);
		if (createdAt != null && at.isBefore(createdAt)) {
			throw new IllegalArgumentException("Invalid vehicle time");
		}
	}
}
