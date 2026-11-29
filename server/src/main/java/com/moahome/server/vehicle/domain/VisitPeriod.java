package com.moahome.server.vehicle.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Objects;

/** 시작일을 첫날로 세며 날짜 경계는 서버·목록·DB 중복 검증에서 같은 한국시간 기준을 사용합니다. */
public record VisitPeriod(LocalDate startDate, int allowedDays) {
	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	public static final int MAX_DAYS = 365;

	public VisitPeriod {
		Objects.requireNonNull(startDate);
		if (allowedDays < 1 || allowedDays > MAX_DAYS || startDate.getYear() < 1 || startDate.getYear() > 9998) {
			throw new IllegalArgumentException("Invalid visit period");
		}
	}

	/** 오늘 기본값은 최초 처리에서만 확정하며 재시도는 저장된 작업을 먼저 확인합니다. */
	public static VisitPeriod register(LocalDate start, int days, LocalDate today) {
		var period = new VisitPeriod(start == null ? today : start, days);
		if (period.startDate().isBefore(today)) {
			throw new IllegalArgumentException("Past visit start date");
		}
		return period;
	}

	public LocalDate endExclusive() {
		return startDate.plusDays(allowedDays);
	}

	public LocalDate endDate() {
		return endExclusive().minusDays(1);
	}

	public OffsetDateTime startsAt() {
		return startDate.atStartOfDay(ZONE).toOffsetDateTime();
	}

	public OffsetDateTime expiresAt() {
		return endExclusive().atStartOfDay(ZONE).toOffsetDateTime();
	}
}
