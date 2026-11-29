package com.moahome.server.vehicle.exception;

import org.springframework.http.HttpStatus;
import com.moahome.server.common.error.BusinessException;

public class VehicleException extends BusinessException {

	public VehicleException(HttpStatus status, String code, String message) {
		super(status, code, message);
	}

	public static VehicleException conflict(String code) {
		return new VehicleException(HttpStatus.CONFLICT, code, "차량 정보가 변경되었거나 중복됩니다. 최신 정보를 확인해주세요.");
	}

	public static VehicleException notFound() {
		return new VehicleException(HttpStatus.NOT_FOUND, "VEHICLE_NOT_FOUND", "차량 등록을 찾을 수 없습니다.");
	}
}
