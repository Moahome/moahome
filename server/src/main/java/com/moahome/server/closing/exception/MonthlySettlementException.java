package com.moahome.server.closing.exception;

import org.springframework.http.HttpStatus;

import com.moahome.server.common.error.BusinessException;

public class MonthlySettlementException extends BusinessException {
	public MonthlySettlementException(HttpStatus status, String code, String message) {
		super(status, code, message);
	}
}
