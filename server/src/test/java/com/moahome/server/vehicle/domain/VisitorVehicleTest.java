package com.moahome.server.vehicle.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class VisitorVehicleTest {
	private final UUID actor = UUID.randomUUID();

	private final UUID unit = UUID.randomUUID();

	private final OffsetDateTime at = OffsetDateTime.parse("2026-11-29T03:00:00Z");

	private final VehicleDetails details = new VehicleDetails("123가4567", unit, null, null, null, null);

	@Test
	void countsInclusiveDaysAcrossMonthsLeapYearsAndRejectsInvalidInput() {
		var period = VisitPeriod.register(null, 3, LocalDate.of(2026, 11, 29));
		assertThat(period.endDate()).isEqualTo(LocalDate.of(2026, 12, 1));
		assertThat(period.expiresAt()).isEqualTo(OffsetDateTime.parse("2026-12-02T00:00:00+09:00"));
		assertThat(new VisitPeriod(LocalDate.of(2028, 2, 28), 3).endDate()).isEqualTo(LocalDate.of(2028, 3, 1));
		assertThatThrownBy(() -> VisitPeriod.register(LocalDate.of(2026, 11, 28), 1, LocalDate.of(2026, 11, 29)))
		    .isInstanceOf(IllegalArgumentException.class);
		for (int days : new int[]{0, -1, 366, Integer.MAX_VALUE}) {
			assertThatThrownBy(() -> new VisitPeriod(LocalDate.of(2026, 11, 29), days))
			    .isInstanceOf(IllegalArgumentException.class);
		}
	}

	@Test
	void computesScheduledActiveAndExpiredWithoutUpdatingRevision() {
		var vehicle = register(LocalDate.of(2026, 11, 30), 2);
		assertThat(vehicle.statusAt(LocalDate.of(2026, 11, 29))).isEqualTo(VisitStatus.SCHEDULED);
		assertThat(vehicle.statusAt(LocalDate.of(2026, 11, 30))).isEqualTo(VisitStatus.ACTIVE);
		assertThat(vehicle.statusAt(LocalDate.of(2026, 12, 1))).isEqualTo(VisitStatus.ACTIVE);
		assertThat(vehicle.statusAt(LocalDate.of(2026, 12, 2))).isEqualTo(VisitStatus.EXPIRED);
		assertThat(vehicle.getRevision()).isEqualTo(1);
	}

	@Test
	void activeVisitKeepsItsFirstDayAndExpiredVisitCannotBeExtendedOrReleased() {
		var vehicle = register(LocalDate.of(2026, 11, 29), 3);
		assertThatThrownBy(() -> vehicle.revise(1, details, "cipher", "a".repeat(64), null,
		    new VisitPeriod(LocalDate.of(2026, 11, 30), 3), actor, at)).isInstanceOf(IllegalArgumentException.class);
		vehicle.extend(1, 2, actor, at.plusSeconds(1));
		assertThat(vehicle.period().endDate()).isEqualTo(LocalDate.of(2026, 12, 3));
		assertThatThrownBy(() -> vehicle.release(1, actor, at)).hasMessage("VEHICLE_VERSION_CONFLICT");
		var expiredAt = OffsetDateTime.parse("2026-12-03T15:00:00Z");
		assertThatThrownBy(() -> vehicle.extend(2, 1, actor, expiredAt)).hasMessage("VISITOR_VEHICLE_EXPIRED");
		assertThatThrownBy(() -> vehicle.release(2, actor, expiredAt)).hasMessage("VISITOR_VEHICLE_EXPIRED");
		assertThat(vehicle.getRevision()).isEqualTo(2);
	}

	@Test
	void releasedVisitNeverReactivatesAndTotalExtensionCannotExceed365Days() {
		var vehicle = register(LocalDate.of(2026, 11, 29), 365);
		assertThatThrownBy(() -> vehicle.extend(1, 1, actor, at)).isInstanceOf(IllegalArgumentException.class);
		vehicle.release(1, actor, at);
		assertThat(vehicle.statusAt(LocalDate.of(2026, 11, 29))).isEqualTo(VisitStatus.RELEASED);
		assertThatThrownBy(() -> vehicle.extend(2, 1, actor, at)).hasMessage("VISITOR_VEHICLE_RELEASED");
		assertThat(vehicle.getRevision()).isEqualTo(2);
	}

	private VisitorVehicle register(LocalDate start, int days) {
		return VisitorVehicle.register(UUID.randomUUID(), UUID.randomUUID(), details, "cipher", "a".repeat(64), null,
		    new VisitPeriod(start, days), actor, at);
	}
}
