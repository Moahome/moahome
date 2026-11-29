package com.moahome.server.vehicle.dto;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.validation.constraints.*;
import com.moahome.server.common.validation.TextInput;
import com.moahome.server.common.validation.TextValues;
import com.moahome.server.vehicle.domain.VehicleDetails;

public final class VisitorVehicleRequests {
	private VisitorVehicleRequests() {
	}

	public record Save(@NotNull UUID requestId, @Positive Long expectedRevision,
	    @TextInput(max = 100) String plateNumber, @NotNull UUID unitId, LocalDate startDate,
	    @NotNull @Min(1) @Max(365) Integer allowedDays, @TextInput(max = 50, optional = true) String model,
	    @TextInput(max = 30, optional = true) String color, @TextInput(max = 500, optional = true) String memo) {
		public Save {
			plateNumber = TextValues.strip(plateNumber);
			model = TextValues.optional(model);
			color = TextValues.optional(color);
			memo = TextValues.optional(memo);
		}

		public VehicleDetails details() {
			return new VehicleDetails(plateNumber, unitId, null, model, color, memo);
		}

		@Override
		public String toString() {
			return "VisitorVehicleSave[REDACTED]";
		}
	}

	public record Extend(@NotNull UUID requestId, @NotNull @Positive Long expectedRevision,
	    @NotNull @Min(1) @Max(365) Integer additionalDays) {
	}
}
