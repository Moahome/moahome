package com.moahome.server.vehicle.service;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.moahome.server.property.domain.*;
import com.moahome.server.property.repo.*;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.vehicle.exception.VehicleException;

/** 주민·방문 차량이 세대 변경과 같은 관리대상 잠금·현재 소속 검증을 사용합니다. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class VehicleWriteAccess {
	private final ManagementAccessService access;

	private final PropertyRepository properties;

	private final UnitRepository units;

	private final BuildingRepository buildings;

	public VehicleWriteAccess(ManagementAccessService access, PropertyRepository properties, UnitRepository units,
	    BuildingRepository buildings) {
		this.access = access;
		this.properties = properties;
		this.units = units;
		this.buildings = buildings;
	}

	/** 대기 중 권한이 회수될 수 있어 잠금 획득 뒤 현재 관리자 참여를 다시 확인합니다. */
	public Property lock(UUID actor, UUID property) {
		access.getManagementContext(actor, property);
		Property target = properties.findForUnitUpdate(property).orElseThrow(VehicleException::notFound);
		access.getManagementContext(actor, property);
		return target;
	}

	/** 같은 대상의 미삭제·비활성 아님 세대와 동 구성만 등록 대상으로 허용합니다. */
	public Unit requireUnit(Property property, UUID id) {
		Unit unit = units.findByIdAndPropertyIdAndDeletedAtIsNull(id, property.getId())
		    .filter(item -> item.getStatus() != UnitStatus.INACTIVE).orElseThrow(this::invalidTarget);
		Building building = unit.getBuildingId() == null
		    ? null
		    : buildings.findByIdAndPropertyIdAndDeletedAtIsNull(unit.getBuildingId(), property.getId())
		        .filter(item -> item.getStatus() == BuildingStatus.ACTIVE).orElseThrow(this::invalidTarget);
		if (property.isHasBuildings() != (building != null)) {
			throw invalidTarget();
		}
		return unit;
	}

	private VehicleException invalidTarget() {
		return new VehicleException(HttpStatus.BAD_REQUEST, "INVALID_VEHICLE_TARGET", "현재 세대와 연결 주민을 확인해주세요.");
	}
}
