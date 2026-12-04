package com.moahome.server.payment.dto;

import java.util.UUID;
import java.time.LocalDate;
import jakarta.validation.constraints.Pattern;
import com.moahome.server.common.validation.TextInput;
import jakarta.validation.constraints.NotNull;

public final class PaymentRefundRequests {
	private PaymentRefundRequests() { }
	public record Match(@NotNull LocalDate date, @NotNull @Pattern(regexp = "[0-9]{1,15}") String amount,
		@TextInput(max = 1000) String payer) { }
	public record Create(@NotNull UUID id, @NotNull UUID transactionId, @NotNull UUID paymentId) { }
}
