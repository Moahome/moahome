package com.moahome.server.common.error;

import java.sql.SQLException;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;

public final class ErrorResponses {

	private ErrorResponses() {
	}

	/** 업무별 코드·문구는 호출자가 정하고 모든 공통 오류 응답의 캐시를 차단합니다. */
	public static ResponseEntity<ErrorResponse> of(HttpStatusCode status, String code, String message) {
		return of(status.value(), code, message);
	}

	/** 인증 challenge나 파일 요청의 JSON Content-Type 등 전송별 추가 헤더는 호출자가 지정합니다. */
	public static ResponseEntity.BodyBuilder builder(HttpStatusCode status) {
		return builder(status.value());
	}

	public static ResponseEntity.BodyBuilder builder(int status) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore());
	}

	public static ResponseEntity<ErrorResponse> of(int status, String code, String message) {
		return builder(status).body(new ErrorResponse(code, message));
	}

	/** 월 마감의 공통 제약은 원천 업무와 무관하게 같은 오류를 반환하고 DB 예외 원문은 노출하지 않습니다. */
	public static ResponseEntity<ErrorResponse> databaseConflict(Throwable exception, String code, String message) {
		for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
			if ((cause instanceof ConstraintViolationException violation
			    && "monthly_settlement_period_locked".equals(violation.getConstraintName()))
			    || (cause instanceof SQLException sql && "23514".equals(sql.getSQLState())
			        && sql.getMessage().contains("Monthly settlement period locked"))) {
				return of(HttpStatus.CONFLICT, "SETTLEMENT_PERIOD_LOCKED",
				    "마감된 월의 자료입니다. 정산 현황에서 마감을 해제한 뒤 변경해주세요.");
			}
		}
		return of(HttpStatus.CONFLICT, code, message);
	}
}
