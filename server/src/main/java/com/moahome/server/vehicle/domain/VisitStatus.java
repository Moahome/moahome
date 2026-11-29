package com.moahome.server.vehicle.domain;

/** 시간에 따른 허용 상태이며 실제 진입·출차 여부를 의미하지 않습니다. */
public enum VisitStatus {
	SCHEDULED, ACTIVE, EXPIRED, RELEASED
}
