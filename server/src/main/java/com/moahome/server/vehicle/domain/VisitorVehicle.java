package com.moahome.server.vehicle.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import com.moahome.server.vehicle.exception.VehicleException;

@Getter
@Entity
@Table(name = "visitor_vehicles")
public class VisitorVehicle {
	@Id
	private UUID id;

	@Column(name = "property_id", nullable = false)
	private UUID propertyId;

	@Column(name = "unit_id", nullable = false)
	private UUID unitId;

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

	@Column(name = "start_date", nullable = false)
	private LocalDate startDate;

	@Column(name = "allowed_days", nullable = false)
	private int allowedDays;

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

	protected VisitorVehicle() {
	}

	/** 방문 원본은 등록 작업 ID로 식별하고 개인정보는 보호된 값만 저장합니다. */
	public static VisitorVehicle register(UUID id, UUID property, VehicleDetails details, String plate, String hash,
	    String memo, VisitPeriod period, UUID actor, OffsetDateTime at) {
		VisitPeriod.register(period.startDate(), period.allowedDays(),
		    at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate());
		var vehicle = new VisitorVehicle();
		vehicle.id = Objects.requireNonNull(id);
		vehicle.propertyId = Objects.requireNonNull(property);
		vehicle.apply(details, plate, hash, memo, period, actor, at);
		vehicle.revision = 1;
		vehicle.createdAt = at;
		vehicle.createdBy = actor;
		return vehicle;
	}

	/** 시작한 방문의 첫날은 유지하고 아직 끝나지 않은 기간 안에서만 정정합니다. */
	public void revise(long expected, VehicleDetails details, String plate, String hash, String memo,
	    VisitPeriod period, UUID actor, OffsetDateTime at) {
		LocalDate today = at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate();
		requireEditable(expected, today);
		if ((startDate.isAfter(today) && period.startDate().isBefore(today))
		    || (!startDate.isAfter(today) && !startDate.equals(period.startDate()))
		    || !period.endExclusive().isAfter(today)) {
			throw new IllegalArgumentException("Invalid visit period change");
		}
		apply(details, plate, hash, memo, period, actor, at);
		revision++;
	}

	/** 연장은 기존 종료일에 추가 일수를 더하며 시작일부터 총 365일을 넘지 않습니다. */
	public void extend(long expected, int additionalDays, UUID actor, OffsetDateTime at) {
		requireEditable(expected, at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate());
		if (additionalDays < 1 || additionalDays > VisitPeriod.MAX_DAYS) {
			throw new IllegalArgumentException("Invalid visit extension");
		}
		VisitPeriod period = new VisitPeriod(startDate, Math.addExact(allowedDays, additionalDays));
		requireActorTime(actor, at);
		allowedDays = period.allowedDays();
		updatedAt = at;
		updatedBy = actor;
		revision++;
	}

	/** 해제 이력은 보존하고 동일 번호의 다음 방문을 막는 중복 제약에서만 제외합니다. */
	public void release(long expected, UUID actor, OffsetDateTime at) {
		requireEditable(expected, at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate());
		requireActorTime(actor, at);
		releasedAt = at;
		updatedAt = at;
		updatedBy = actor;
		revision++;
	}

	/** 만료는 저장 상태나 버전을 바꾸지 않고 조회 시점의 한국 날짜로 계산합니다. */
	public VisitStatus statusAt(LocalDate today) {
		if (releasedAt != null) {
			return VisitStatus.RELEASED;
		}
		if (today.isBefore(startDate)) {
			return VisitStatus.SCHEDULED;
		}
		return today.isBefore(period().endExclusive()) ? VisitStatus.ACTIVE : VisitStatus.EXPIRED;
	}

	public VisitPeriod period() {
		return new VisitPeriod(startDate, allowedDays);
	}

	/** 외부 소속·중복 검증 전에도 해제·만료·오래된 원본 요청을 같은 기준으로 거부합니다. */
	public void requireEditable(long expected, LocalDate today) {
		VisitStatus status = statusAt(today);
		if (status == VisitStatus.RELEASED || status == VisitStatus.EXPIRED) {
			throw VehicleException
			    .conflict(status == VisitStatus.RELEASED ? "VISITOR_VEHICLE_RELEASED" : "VISITOR_VEHICLE_EXPIRED");
		}
		if (revision != expected) {
			throw VehicleException.conflict("VEHICLE_VERSION_CONFLICT");
		}
	}

	/** 모든 불변식 검증을 마친 뒤 한 번에 반영해 실패한 정정이 일부만 남지 않게 합니다. */
	private void apply(VehicleDetails details, String plate, String hash, String memo, VisitPeriod period, UUID actor,
	    OffsetDateTime at) {
		requireActorTime(actor, at);
		Objects.requireNonNull(period);
		if (plate == null || plate.isBlank() || hash == null || !hash.matches("[0-9a-f]{64}")
		    || details.residentId() != null) {
			throw new IllegalArgumentException("Invalid protected visitor details");
		}
		unitId = details.unitId();
		plateEncrypted = plate;
		plateHmac = hash;
		model = details.model();
		color = details.color();
		memoEncrypted = memo;
		startDate = period.startDate();
		allowedDays = period.allowedDays();
		updatedBy = actor;
		updatedAt = at;
	}

	private void requireActorTime(UUID actor, OffsetDateTime at) {
		Objects.requireNonNull(actor);
		Objects.requireNonNull(at);
		if (createdAt != null && at.isBefore(createdAt)) {
			throw new IllegalArgumentException("Invalid visit time");
		}
	}
}
