package com.moahome.server.vehicle.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import com.moahome.server.common.validation.TextValues;

/** 입력 정리는 저장·중복 판정·재시도에서 동일하게 적용합니다. 국가별 번호 형식을 추정하지 않습니다. */
public record VehicleDetails(String plateNumber, UUID unitId, UUID residentId, String model, String color,
    String memo) {

	public VehicleDetails {
		plateNumber = normalizePlate(plateNumber);
		Objects.requireNonNull(unitId);
		model = TextValues.optional(model, 50);
		color = TextValues.optional(color, 30);
		memo = TextValues.optional(memo, 500);
	}

	/** 공백·Unicode 표현·영문 대소문자 차이로 같은 번호가 중복 저장되지 않게 합니다. */
	public static String normalizePlate(String value) {
		String normalized = Normalizer.normalize(TextValues.required(value, 100), Normalizer.Form.NFC)
		    .replaceAll("(?U)\\s+", "").toUpperCase(Locale.ROOT);
		if (normalized.codePoints().anyMatch(Character::isISOControl)) {
			throw new IllegalArgumentException("Invalid vehicle plate");
		}
		return TextValues.required(normalized, 20);
	}

	@Override
	public String toString() {
		return "VehicleDetails[REDACTED]";
	}
}
