package com.moahome.server.vehicle.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.moahome.server.common.security.PaymentTextSecurity;
import com.moahome.server.property.domain.*;
import com.moahome.server.property.repo.*;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.resident.domain.UnitResident;
import com.moahome.server.resident.repo.*;
import com.moahome.server.resident.repo.ResidentRepository.IdentityState;
import com.moahome.server.vehicle.domain.*;
import com.moahome.server.vehicle.domain.ResidentVehicle.Status;
import com.moahome.server.vehicle.dto.*;
import com.moahome.server.vehicle.exception.VehicleException;
import com.moahome.server.vehicle.repo.*;

@Service
@Transactional(readOnly = true)
public class ResidentVehicleService {
	private final ManagementAccessService access;

	private final VehicleWriteAccess writeAccess;

	private final VehicleRequestFingerprint fingerprints;

	private final UnitRepository units;

	private final BuildingRepository buildings;

	private final ResidentRepository residents;

	private final UnitResidentRepository relations;

	private final ResidentVehicleRepository vehicles;

	private final VehicleCommandRepository commands;

	private final PaymentTextSecurity security;

	private final Clock clock;

	public ResidentVehicleService(ManagementAccessService access, VehicleWriteAccess writeAccess,
	    VehicleRequestFingerprint fingerprints, UnitRepository units, BuildingRepository buildings,
	    ResidentRepository residents, UnitResidentRepository relations, ResidentVehicleRepository vehicles,
	    VehicleCommandRepository commands, @Lazy PaymentTextSecurity security, Clock clock) {
		this.access = access;
		this.writeAccess = writeAccess;
		this.fingerprints = fingerprints;
		this.units = units;
		this.buildings = buildings;
		this.residents = residents;
		this.relations = relations;
		this.vehicles = vehicles;
		this.commands = commands;
		this.security = security;
		this.clock = clock;
	}

	/** 관리대상 권한을 먼저 확인하고 등록 상태·세대별로 안정적인 순서의 페이지를 반환합니다. */
	public VehicleListResponse list(UUID actor, UUID property, UUID unit, Status status, int page, int size) {
		access.getManagementContext(actor, property);
		if (page < 0 || size < 1 || size > 100 || status == null) {
			throw new IllegalArgumentException("Invalid vehicle page");
		}
		Specification<ResidentVehicle> filter = (root, query, cb) -> cb.and(cb.equal(root.get("propertyId"), property),
		    cb.equal(root.get("status"), status), unit == null ? cb.conjunction() : cb.equal(root.get("unitId"), unit));
		var result = vehicles.findAll(filter,
		    PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id")));
		return new VehicleListResponse(responses(property, result.getContent()), page, size, result.getTotalElements(),
		    result.getTotalPages());
	}

	/** 다른 관리대상의 차량 ID는 같은 없음 응답으로 처리합니다. */
	public VehicleResponse get(UUID actor, UUID property, UUID vehicle) {
		access.getManagementContext(actor, property);
		return response(requireVehicle(property, vehicle));
	}

	/** 등록·작업 기록을 함께 커밋하고 동일 키의 재시도에는 현재 자료와 최초 적용 버전을 반환합니다. */
	@Transactional
	public VehicleMutationResponse register(UUID actor, UUID property, VehicleRequests.Save request) {
		Property target = writeAccess.lock(actor, property);
		if (request.requestId() == null || request.expectedRevision() != null) {
			throw new IllegalArgumentException("Invalid vehicle registration");
		}
		VehicleDetails details = request.details();
		String fingerprint = fingerprint(details, null);
		VehicleMutationResponse previous = replay(actor, property, request.requestId(), request.requestId(), "REGISTER",
		    fingerprint);
		if (previous != null) {
			return previous;
		}
		if (vehicles.existsById(request.requestId())) {
			throw VehicleException.conflict("VEHICLE_REQUEST_CONFLICT");
		}
		UUID relation = validateTarget(target, details);
		var plate = security.protect(details.plateNumber());
		requireUnique(property, plate.hmac(), request.requestId());
		OffsetDateTime at = OffsetDateTime.now(clock);
		var vehicle = ResidentVehicle.register(request.requestId(), property, details.unitId(), relation,
		    plate.encrypted(), plate.hmac(), details, protectMemo(details), actor, at);
		vehicles.saveAndFlush(vehicle);
		return record(actor, request.requestId(), "REGISTER", fingerprint, vehicle, at);
	}

	/** 같은 관리대상의 세대·주민 이동과 잠금을 공유해 검증 뒤 소속이 바뀌는 경합을 막습니다. */
	@Transactional
	public VehicleMutationResponse update(UUID actor, UUID property, UUID id, VehicleRequests.Save request) {
		Property target = writeAccess.lock(actor, property);
		requireMutation(request.requestId(), request.expectedRevision());
		VehicleDetails details = request.details();
		String fingerprint = fingerprint(details, request.expectedRevision());
		VehicleMutationResponse previous = replay(actor, property, id, request.requestId(), "UPDATE", fingerprint);
		if (previous != null) {
			return previous;
		}
		var vehicle = requireVehicle(property, id);
		UUID relation = validateTarget(target, details);
		var plate = security.protect(details.plateNumber());
		requireUnique(property, plate.hmac(), id);
		OffsetDateTime at = OffsetDateTime.now(clock);
		vehicle.revise(request.expectedRevision(), details.unitId(), relation, plate.encrypted(), plate.hmac(), details,
		    protectMemo(details), actor, at);
		vehicles.flush();
		return record(actor, request.requestId(), "UPDATE", fingerprint, vehicle, at);
	}

	/** 오래된 소속도 관리자가 해제할 수 있고 주민·세대 원본은 변경하지 않습니다. */
	@Transactional
	public VehicleMutationResponse release(UUID actor, UUID property, UUID id, VehicleRequests.Release request) {
		writeAccess.lock(actor, property);
		requireMutation(request.requestId(), request.expectedRevision());
		String fingerprint = fingerprint(null, request.expectedRevision());
		VehicleMutationResponse previous = replay(actor, property, id, request.requestId(), "RELEASE", fingerprint);
		if (previous != null) {
			return previous;
		}
		var vehicle = requireVehicle(property, id);
		OffsetDateTime at = OffsetDateTime.now(clock);
		vehicle.release(request.expectedRevision(), actor, at);
		vehicles.flush();
		return record(actor, request.requestId(), "RELEASE", fingerprint, vehicle, at);
	}

	private void requireMutation(UUID request, Long revision) {
		if (request == null || revision == null || revision < 1) {
			throw new IllegalArgumentException("Invalid vehicle mutation");
		}
	}

	/** 삭제·비활성 세대와 다른 세대의 주민은 저장하지 않으며 로그인 가입 여부는 요구하지 않습니다. */
	private UUID validateTarget(Property property, VehicleDetails details) {
		Unit unit = writeAccess.requireUnit(property, details.unitId());
		if (details.residentId() == null) {
			return null;
		}
		residents.findIdentityStates(property.getId(), List.of(details.residentId())).stream()
		    .filter(item -> item.getDeletedAt() == null && "ACTIVE".equals(item.getStatus())).findFirst()
		    .orElseThrow(this::invalidTarget);
		return relations
		    .findByPropertyIdAndResidentIdAndStatusAndDeletedAtIsNull(property.getId(), details.residentId(), "ACTIVE")
		    .filter(item -> item.getUnitId().equals(unit.getId())).orElseThrow(this::invalidTarget).getId();
	}

	private VehicleException invalidTarget() {
		return new VehicleException(HttpStatus.BAD_REQUEST, "INVALID_VEHICLE_TARGET", "현재 세대와 연결 주민을 확인해주세요.");
	}

	private ResidentVehicle requireVehicle(UUID property, UUID vehicle) {
		return vehicles.findByIdAndPropertyId(vehicle, property).orElseThrow(VehicleException::notFound);
	}

	private void requireUnique(UUID property, String hash, UUID id) {
		if (vehicles.existsByPropertyIdAndPlateHmacAndStatusAndIdNot(property, hash, Status.ACTIVE, id)) {
			throw VehicleException.conflict("VEHICLE_PLATE_DUPLICATE");
		}
	}

	private String protectMemo(VehicleDetails details) {
		return details.memo() == null ? null : security.protect(details.memo()).encrypted();
	}

	/** 재시도도 현재 권한 검증 뒤 처리하며 과거 응답으로 자료를 되돌리지 않습니다. */
	private VehicleMutationResponse replay(UUID actor, UUID property, UUID vehicle, UUID request, String action,
	    String fingerprint) {
		var command = commands.findById(request).orElse(null);
		if (command == null) {
			return null;
		}
		command.requireSame(actor, property, vehicle, action, fingerprint);
		return new VehicleMutationResponse(request, command.getAppliedRevision(), true,
		    response(requireVehicle(property, vehicle)));
	}

	private VehicleMutationResponse record(UUID actor, UUID request, String action, String fingerprint,
	    ResidentVehicle vehicle, OffsetDateTime at) {
		commands.saveAndFlush(new VehicleCommand(request, actor, action, fingerprint, vehicle, at));
		return new VehicleMutationResponse(request, vehicle.getRevision(), false, response(vehicle));
	}

	/** 길이를 붙인 정규 입력의 SHA-256을 HMAC 처리해 내부 공백 차이와 null을 구분하고 원문은 남기지 않습니다. */
	private String fingerprint(VehicleDetails details, Long revision) {
		List<Object> values = details == null
		    ? Arrays.asList(revision)
		    : Arrays.asList(revision, details.plateNumber(), details.unitId(), details.residentId(), details.model(),
		        details.color(), details.memo());
		return fingerprints.hash("resident-vehicle-command", values);
	}

	private VehicleResponse response(ResidentVehicle vehicle) {
		return responses(vehicle.getPropertyId(), List.of(vehicle)).getFirst();
	}

	/** 페이지의 소속을 일괄 조회하고 과거 관계를 새 입주자에게 다시 연결하지 않습니다. 연락처는 조회하지 않습니다. */
	private List<VehicleResponse> responses(UUID property, List<ResidentVehicle> items) {
		if (items.isEmpty()) {
			return List.of();
		}
		Map<UUID, Unit> unitMap = index(units.findAllById(items.stream().map(ResidentVehicle::getUnitId).toList()),
		    Unit::getId);
		Map<UUID, Building> buildingMap = index(buildings.findByPropertyId(property), Building::getId);
		Map<UUID, UnitResident> relationMap = index(
		    relations
		        .findAllById(items.stream().map(ResidentVehicle::getUnitResidentId).filter(Objects::nonNull).toList()),
		    UnitResident::getId);
		Map<UUID, IdentityState> residentMap = relationMap.isEmpty()
		    ? Map.of()
		    : index(residents.findIdentityStates(property,
		        relationMap.values().stream().map(UnitResident::getResidentId).toList()), IdentityState::getId);
		return items.stream().map(vehicle -> {
			Unit unit = unitMap.get(vehicle.getUnitId());
			Building building = unit == null ? null : buildingMap.get(unit.getBuildingId());
			boolean validUnit = unit != null && unit.getDeletedAt() == null && unit.getStatus() != UnitStatus.INACTIVE
			    && (unit.getBuildingId() == null || (building != null && building.getDeletedAt() == null
			        && building.getStatus() == BuildingStatus.ACTIVE));
			UnitResident relation = relationMap.get(vehicle.getUnitResidentId());
			IdentityState resident = relation == null ? null : residentMap.get(relation.getResidentId());
			boolean validResident = validUnit && relation != null && relation.getUnitId().equals(vehicle.getUnitId())
			    && relation.getDeletedAt() == null && "ACTIVE".equals(relation.getStatus()) && resident != null
			    && resident.getDeletedAt() == null && "ACTIVE".equals(resident.getStatus());
			boolean needsReview = !validUnit || (vehicle.getUnitResidentId() != null && !validResident);
			return new VehicleResponse(vehicle.getId(), security.decrypt(vehicle.getPlateEncrypted()),
			    vehicle.getUnitId(), unit == null ? null : unit.getBuildingId(),
			    building == null ? null : building.getName(), unit == null ? null : unit.getUnitNumber(),
			    validResident ? resident.getId() : null, validResident ? resident.getName() : null, needsReview,
			    vehicle.getModel(), vehicle.getColor(), security.decrypt(vehicle.getMemoEncrypted()),
			    vehicle.getStatus(), vehicle.getRevision(), vehicle.getCreatedAt(), vehicle.getUpdatedAt(),
			    vehicle.getReleasedAt());
		}).toList();
	}

	private <T> Map<UUID, T> index(List<T> items, Function<T, UUID> id) {
		return items.stream().collect(Collectors.toMap(id, Function.identity()));
	}
}
