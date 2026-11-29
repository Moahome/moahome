package com.moahome.server.vehicle.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import com.moahome.server.common.security.PaymentTextSecurity;

@Component
public class VehicleRequestFingerprint {
	private final PaymentTextSecurity security;

	public VehicleRequestFingerprint(@Lazy PaymentTextSecurity security) {
		this.security = security;
	}

	/** null·내부 공백을 길이로 구분하고 SHA-256 뒤 용도별 HMAC을 적용해 원문 없이 재시도를 판정합니다. */
	public String hash(String scope, List<?> values) {
		StringBuilder framed = new StringBuilder();
		for (Object value : values) {
			String text = value == null ? null : value.toString();
			framed.append(text == null ? -1 : text.length()).append(':');
			if (text != null) {
				framed.append(text);
			}
		}
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
			    .digest(framed.toString().getBytes(StandardCharsets.UTF_8));
			return security.nameHash(scope + ":" + HexFormat.of().formatHex(digest));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("Vehicle fingerprint unavailable");
		}
	}
}
