package com.moahome.server.vehicle.domain;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import com.moahome.server.vehicle.exception.VehicleException;
import static org.assertj.core.api.Assertions.*;

class ResidentVehicleTest {
	private final UUID unit = UUID.randomUUID();

	private final UUID actor = UUID.randomUUID();

	private final OffsetDateTime at = OffsetDateTime.parse("2026-11-29T01:00:00Z");

	@Test
	void normalizesPlateAndOptionalValuesWithoutAssumingNationalFormat() {
		var details = new VehicleDetails("  ab 12 가 3456  ", unit, null, " 차종 ", " ", null);
		assertThat(details.plateNumber()).isEqualTo("AB12가3456");
		assertThat(details.model()).isEqualTo("차종");
		assertThat(details.color()).isNull();
		assertThat(details.toString()).doesNotContain("3456");
		assertThatThrownBy(() -> new VehicleDetails(" ", unit, null, null, null, null))
		    .isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new VehicleDetails("가".repeat(21), unit, null, null, null, null))
		    .isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsStaleRevisionAndCannotReactivateReleasedVehicle() {
		var details = new VehicleDetails("123가4567", unit, null, null, null, null);
		var vehicle = ResidentVehicle.register(UUID.randomUUID(), UUID.randomUUID(), unit, null, "cipher",
		    "a".repeat(64), details, null, actor, at);
		assertThatThrownBy(() -> vehicle.release(2, actor, at.plusSeconds(1))).isInstanceOf(VehicleException.class)
		    .hasMessage("VEHICLE_VERSION_CONFLICT");
		vehicle.revise(1, unit, null, "cipher2", "b".repeat(64), details, null, actor, at.plusSeconds(1));
		vehicle.release(2, actor, at.plusSeconds(2));
		assertThat(vehicle.getRevision()).isEqualTo(3);
		assertThat(vehicle.getStatus()).isEqualTo(ResidentVehicle.Status.RELEASED);
		assertThatThrownBy(() -> vehicle.revise(3, unit, null, "cipher", "a".repeat(64), details, null, actor, at))
		    .isInstanceOf(VehicleException.class).hasMessage("VEHICLE_RELEASED");
		assertThat(vehicle.getReleasedAt()).isEqualTo(at.plusSeconds(2));
	}
}
