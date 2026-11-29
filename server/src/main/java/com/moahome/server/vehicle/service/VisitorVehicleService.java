package com.moahome.server.vehicle.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.moahome.server.common.security.PaymentTextSecurity;
import com.moahome.server.property.domain.*;
import com.moahome.server.property.repo.*;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.vehicle.domain.*;
import com.moahome.server.vehicle.dto.*;
import com.moahome.server.vehicle.exception.VehicleException;
import com.moahome.server.vehicle.repo.*;

@Service
@Transactional(readOnly = true)
public class VisitorVehicleService {
	private final ManagementAccessService access;

	private final VehicleWriteAccess writeAccess;

	private final VehicleRequestFingerprint fingerprints;

	private final UnitRepository units;

	private final BuildingRepository buildings;

	private final VisitorVehicleRepository vehicles;

	private final VisitorVehicleCommandRepository commands;

	private final PaymentTextSecurity security;

	private final Clock clock;

	public VisitorVehicleService(ManagementAccessService access, VehicleWriteAccess writeAccess,
	    VehicleRequestFingerprint fingerprints, UnitRepository units, BuildingRepository buildings,
	    VisitorVehicleRepository vehicles, VisitorVehicleCommandRepository commands, @Lazy PaymentTextSecurity security,
	    Clock clock) {
		this.access = access;
		this.writeAccess = writeAccess;
		this.fingerprints = fingerprints;
		this.units = units;
		this.buildings = buildings;
		this.vehicles = vehicles;
		this.commands = commands;
		this.security = security;
		this.clock = clock;
	}

	/** 현재 시각을 한 번 정해 목록 필터·건수·응답 상태가 자정 경계에서도 같은 기준을 사용합니다. */
	public VisitorVehicleListResponse list(UUID actor, UUID property, UUID unit, VisitStatus status, int page,
	    int size) {
		access.getManagementContext(actor, property);
		if (page < 0 || size < 1 || size > 100) {
			throw new IllegalArgumentException("Invalid visitor page");
		}
		OffsetDateTime at = OffsetDateTime.now(clock);
		var result = vehicles.findPage(property, unit, status == null ? "" : status.name(),
		    at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate(), PageRequest.of(page, size));
		return new VisitorVehicleListResponse(responses(property, result.getContent(), at), page, size,
		    result.getTotalElements(), result.getTotalPages(), at);
	}

	/** 다른 관리대상의 방문은 같은 없음 응답으로 처리하며 현재 날짜로 상태를 계산합니다. */
	public VisitorVehicleResponse get(UUID actor, UUID property, UUID id) {
		access.getManagementContext(actor, property);
		return response(requireVehicle(property, id), OffsetDateTime.now(clock));
	}

	/** 시작일 기본값은 최초 저장에서만 정하고 날짜가 지난 재시도도 원래 작업을 먼저 복원합니다. */
	@Transactional
	public VisitorVehicleMutationResponse register(UUID actor, UUID property, VisitorVehicleRequests.Save request) {
		Property target = writeAccess.lock(actor, property);
		requireSave(request, false);
		VehicleDetails details = request.details();
		String fingerprint = fingerprint(request, details);
		VisitorVehicleMutationResponse previous = replay(actor, property, request.requestId(), request.requestId(),
		    "REGISTER", fingerprint);
		if (previous != null) {
			return previous;
		}
		if (vehicles.existsById(request.requestId())) {
			throw VehicleException.conflict("VEHICLE_REQUEST_CONFLICT");
		}
		OffsetDateTime at = OffsetDateTime.now(clock);
		VisitPeriod period = VisitPeriod.register(request.startDate(), request.allowedDays(),
		    at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate());
		writeAccess.requireUnit(target, details.unitId());
		var plate = security.protect(details.plateNumber());
		requireNoOverlap(property, plate.hmac(), request.requestId(), period);
		var vehicle = VisitorVehicle.register(request.requestId(), property, details, plate.encrypted(), plate.hmac(),
		    protectMemo(details), period, actor, at);
		vehicles.saveAndFlush(vehicle);
		return record(actor, request.requestId(), "REGISTER", fingerprint, vehicle, null, at);
	}

	/** 예정 방문의 날짜 정정과 시작한 방문의 소속·기간 정정을 동일 원본 버전으로 처리합니다. */
	@Transactional
	public VisitorVehicleMutationResponse update(UUID actor, UUID property, UUID id,
	    VisitorVehicleRequests.Save request) {
		Property target = writeAccess.lock(actor, property);
		requireSave(request, true);
		VehicleDetails details = request.details();
		String fingerprint = fingerprint(request, details);
		VisitorVehicleMutationResponse previous = replay(actor, property, id, request.requestId(), "UPDATE",
		    fingerprint);
		if (previous != null) {
			return previous;
		}
		VisitorVehicle vehicle = requireVehicle(property, id);
		OffsetDateTime at = OffsetDateTime.now(clock);
		vehicle.requireEditable(request.expectedRevision(), at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate());
		VisitPeriod before = vehicle.period();
		VisitPeriod period = new VisitPeriod(request.startDate(), request.allowedDays());
		writeAccess.requireUnit(target, details.unitId());
		var plate = security.protect(details.plateNumber());
		requireNoOverlap(property, plate.hmac(), id, period);
		vehicle.revise(request.expectedRevision(), details, plate.encrypted(), plate.hmac(), protectMemo(details),
		    period, actor, at);
		vehicles.flush();
		return record(actor, request.requestId(), "UPDATE", fingerprint, vehicle, before, at);
	}

	/** 기존 종료일에서 추가하며 겹치는 예약·최대 총 일수·현재 버전을 잠금 아래 함께 확인합니다. */
	@Transactional
	public VisitorVehicleMutationResponse extend(UUID actor, UUID property, UUID id,
	    VisitorVehicleRequests.Extend request) {
		Property target = writeAccess.lock(actor, property);
		requireMutation(request.requestId(), request.expectedRevision());
		if (request.additionalDays() == null || request.additionalDays() < 1
		    || request.additionalDays() > VisitPeriod.MAX_DAYS) {
			throw new IllegalArgumentException("Invalid visit extension");
		}
		String fingerprint = fingerprints.hash("visitor-vehicle-command",
		    List.of(request.expectedRevision(), request.additionalDays()));
		VisitorVehicleMutationResponse previous = replay(actor, property, id, request.requestId(), "EXTEND",
		    fingerprint);
		if (previous != null) {
			return previous;
		}
		VisitorVehicle vehicle = requireVehicle(property, id);
		OffsetDateTime at = OffsetDateTime.now(clock);
		vehicle.requireEditable(request.expectedRevision(), at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate());
		writeAccess.requireUnit(target, vehicle.getUnitId());
		VisitPeriod before = vehicle.period();
		VisitPeriod after = new VisitPeriod(before.startDate(), before.allowedDays() + request.additionalDays());
		requireNoOverlap(property, vehicle.getPlateHmac(), id, after);
		vehicle.extend(request.expectedRevision(), request.additionalDays(), actor, at);
		vehicles.flush();
		return record(actor, request.requestId(), "EXTEND", fingerprint, vehicle, before, at);
	}

	/** 삭제·비활성 세대에 남은 방문도 해제할 수 있으며 원본과 당시 기간을 보존합니다. */
	@Transactional
	public VisitorVehicleMutationResponse release(UUID actor, UUID property, UUID id, VehicleRequests.Release request) {
		writeAccess.lock(actor, property);
		requireMutation(request.requestId(), request.expectedRevision());
		String fingerprint = fingerprints.hash("visitor-vehicle-command", List.of(request.expectedRevision()));
		VisitorVehicleMutationResponse previous = replay(actor, property, id, request.requestId(), "RELEASE",
		    fingerprint);
		if (previous != null) {
			return previous;
		}
		VisitorVehicle vehicle = requireVehicle(property, id);
		VisitPeriod before = vehicle.period();
		OffsetDateTime at = OffsetDateTime.now(clock);
		vehicle.release(request.expectedRevision(), actor, at);
		vehicles.flush();
		return record(actor, request.requestId(), "RELEASE", fingerprint, vehicle, before, at);
	}

	private void requireSave(VisitorVehicleRequests.Save request, boolean editing) {
		if (request.requestId() == null || request.allowedDays() == null || request.allowedDays() < 1
		    || request.allowedDays() > VisitPeriod.MAX_DAYS || (editing && request.startDate() == null)) {
			throw new IllegalArgumentException("Invalid visitor request");
		}
		if (editing) {
			requireMutation(request.requestId(), request.expectedRevision());
			return;
		}
		if (request.expectedRevision() != null) {
			throw new IllegalArgumentException("Unexpected visitor revision");
		}
	}

	private void requireMutation(UUID request, Long revision) {
		if (request == null || revision == null || revision < 1) {
			throw new IllegalArgumentException("Invalid visitor mutation");
		}
	}

	private VisitorVehicle requireVehicle(UUID property, UUID id) {
		return vehicles.findByIdAndPropertyId(id, property).orElseThrow(
		    () -> new VehicleException(HttpStatus.NOT_FOUND, "VISITOR_VEHICLE_NOT_FOUND", "방문 차량을 찾을 수 없습니다."));
	}

	/** 주민 차량과 구분하고 같은 대상의 해제되지 않은 방문 구간끼리만 중복을 제한합니다. */
	private void requireNoOverlap(UUID property, String hash, UUID id, VisitPeriod period) {
		if (vehicles.overlaps(property, hash, id, period.startDate(), period.endExclusive())) {
			throw VehicleException.conflict("VISITOR_VEHICLE_PERIOD_OVERLAP");
		}
	}

	private String protectMemo(VehicleDetails details) {
		return details.memo() == null ? null : security.protect(details.memo()).encrypted();
	}

	private String fingerprint(VisitorVehicleRequests.Save request, VehicleDetails details) {
		return fingerprints.hash("visitor-vehicle-command",
		    Arrays.asList(request.expectedRevision(), details.plateNumber(), details.unitId(), request.startDate(),
		        request.allowedDays(), details.model(), details.color(), details.memo()));
	}

	/** 재시도는 현재 권한 확인 뒤 원래 적용 버전과 현재 자료를 반환하며 기간을 다시 더하지 않습니다. */
	private VisitorVehicleMutationResponse replay(UUID actor, UUID property, UUID id, UUID request, String action,
	    String fingerprint) {
		var command = commands.findById(request).orElse(null);
		if (command == null) {
			return null;
		}
		command.requireSame(actor, property, id, action, fingerprint);
		return new VisitorVehicleMutationResponse(request, command.getAppliedRevision(), true,
		    response(requireVehicle(property, id), OffsetDateTime.now(clock)));
	}

	private VisitorVehicleMutationResponse record(UUID actor, UUID request, String action, String fingerprint,
	    VisitorVehicle vehicle, VisitPeriod previous, OffsetDateTime at) {
		commands.saveAndFlush(new VisitorVehicleCommand(request, actor, action, fingerprint, vehicle, previous, at));
		return new VisitorVehicleMutationResponse(request, vehicle.getRevision(), false, response(vehicle, at));
	}

	private VisitorVehicleResponse response(VisitorVehicle vehicle, OffsetDateTime at) {
		return responses(vehicle.getPropertyId(), List.of(vehicle), at).getFirst();
	}

	/** 세대·동을 일괄 조회하며 삭제된 소속을 새 세대로 옮기거나 연락처를 추가 조회하지 않습니다. */
	private List<VisitorVehicleResponse> responses(UUID property, List<VisitorVehicle> items, OffsetDateTime at) {
		if (items.isEmpty()) {
			return List.of();
		}
		Map<UUID, Unit> unitMap = units.findAllById(items.stream().map(VisitorVehicle::getUnitId).toList()).stream()
		    .collect(Collectors.toMap(Unit::getId, Function.identity()));
		Map<UUID, Building> buildingMap = buildings.findByPropertyId(property).stream()
		    .collect(Collectors.toMap(Building::getId, Function.identity()));
		return items.stream().map(vehicle -> {
			Unit unit = unitMap.get(vehicle.getUnitId());
			Building building = unit == null ? null : buildingMap.get(unit.getBuildingId());
			boolean valid = unit != null && unit.getDeletedAt() == null && unit.getStatus() != UnitStatus.INACTIVE
			    && (unit.getBuildingId() == null || (building != null && building.getDeletedAt() == null
			        && building.getStatus() == BuildingStatus.ACTIVE));
			VisitPeriod period = vehicle.period();
			return new VisitorVehicleResponse(vehicle.getId(), security.decrypt(vehicle.getPlateEncrypted()),
			    vehicle.getUnitId(), unit == null ? null : unit.getBuildingId(),
			    building == null ? null : building.getName(), unit == null ? null : unit.getUnitNumber(), !valid,
			    vehicle.getModel(), vehicle.getColor(), security.decrypt(vehicle.getMemoEncrypted()),
			    period.startDate(), period.allowedDays(), period.endDate(), period.startsAt(), period.expiresAt(),
			    vehicle.statusAt(at.atZoneSameInstant(VisitPeriod.ZONE).toLocalDate()), vehicle.getRevision(),
			    vehicle.getCreatedAt(), vehicle.getUpdatedAt(), vehicle.getReleasedAt(), at);
		}).toList();
	}
}
