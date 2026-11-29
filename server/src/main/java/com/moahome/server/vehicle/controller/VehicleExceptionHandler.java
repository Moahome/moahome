package com.moahome.server.vehicle.controller;

import org.springframework.web.bind.annotation.RestControllerAdvice;
import com.moahome.server.common.error.BusinessExceptionHandler;

@RestControllerAdvice(assignableTypes = {ResidentVehicleController.class, VisitorVehicleController.class})
public class VehicleExceptionHandler extends BusinessExceptionHandler {
	public VehicleExceptionHandler() {
		super("차량 입력 정보를 확인해주세요.", "VEHICLE_CONFLICT", "차량 정보가 중복되거나 변경되었습니다.", "VEHICLE_SERVICE_UNAVAILABLE",
		    "차량 정보를 일시적으로 처리하지 못했습니다.");
	}
}
