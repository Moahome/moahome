package com.moahome.server.vehicle.repo;

import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.moahome.server.auth.exception.AuthException;
import com.moahome.server.auth.support.MutableClock;
import com.moahome.server.common.security.PaymentTextSecurity;
import com.moahome.server.config.AccountSecurityProperties;
import com.moahome.server.property.domain.*;
import com.moahome.server.property.repo.*;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.user.domain.User;
import com.moahome.server.user.repo.UserRepository;
import com.moahome.server.user.service.UserService;
import com.moahome.server.user.support.PostgresTestServer;
import com.moahome.server.vehicle.domain.*;
import com.moahome.server.vehicle.dto.*;
import com.moahome.server.vehicle.exception.VehicleException;
import com.moahome.server.vehicle.service.*;
import static org.assertj.core.api.Assertions.*;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(FlywayAutoConfiguration.class)
@Import({VisitorVehicleService.class, ResidentVehicleService.class, VehicleWriteAccess.class,
        VehicleRequestFingerprint.class, ManagementAccessService.class, UserService.class,
        VisitorVehiclePersistenceTest.Beans.class})
@ActiveProfiles("database-test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class VisitorVehiclePersistenceTest {
	private static final PostgresTestServer POSTGRES = new PostgresTestServer();

	private static final Instant NOW = Instant.parse("2026-11-29T03:00:00Z");

	private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);

	@Autowired
	VisitorVehicleService service;

	@Autowired
	ResidentVehicleService residentVehicles;

	@Autowired
	PropertyRepository properties;

	@Autowired
	UnitRepository units;

	@Autowired
	BuildingRepository buildings;

	@Autowired
	UserRepository users;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	MutableClock clock;

	@Autowired
	PlatformTransactionManager transactions;

	private UUID actor;

	private Property property;

	private Unit unit;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::jdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::username);
		registry.add("spring.datasource.password", () -> "");
	}

	@AfterAll
	static void stopDatabase() {
		POSTGRES.close();
	}

	@BeforeEach
	void setup() {
		clock.set(NOW);
		actor = users.saveAndFlush(User.create("방문 관리자", null)).getId();
		property = properties.saveAndFlush(Property.create("방문 대상", "주소", null, null, false, now()));
		member(property.getId(), actor, "ADMIN");
		unit = units.saveAndFlush(Unit.create(property, null, "101", null, 1, UnitStatus.ACTIVE, now()));
	}

	@Test
	void todayDefaultIncludesLastDayAndExpiresAtKoreanMidnightWithoutWritingState() {
		var request = save(UUID.randomUUID(), null, "123 가 4567", unit.getId(), null, 3);
		var created = service.register(actor, property.getId(), request);
		assertThat(created.vehicle().startDate()).isEqualTo(TODAY);
		assertThat(created.vehicle().endDate()).isEqualTo(LocalDate.of(2026, 12, 1));
		assertThat(created.vehicle().expiresAt()).isEqualTo(OffsetDateTime.parse("2026-12-02T00:00:00+09:00"));
		assertThat(created.vehicle().status()).isEqualTo(VisitStatus.ACTIVE);
		assertThat(created.vehicle().plateNumber()).isEqualTo("123가4567");
		clock.set(Instant.parse("2026-12-01T14:59:59Z"));
		assertThat(service.get(actor, property.getId(), request.requestId()).status()).isEqualTo(VisitStatus.ACTIVE);
		clock.advance(Duration.ofSeconds(1));
		assertThat(service.get(actor, property.getId(), request.requestId()).status()).isEqualTo(VisitStatus.EXPIRED);
		assertThat(service.list(actor, property.getId(), null, VisitStatus.ACTIVE, 0, 20).totalElements()).isZero();
		assertThat(service.list(actor, property.getId(), unit.getId(), VisitStatus.EXPIRED, 0, 20).totalElements())
		    .isEqualTo(1);
		var replay = service.register(actor, property.getId(), request);
		assertThat(replay.replayed()).isTrue();
		assertThat(replay.vehicle().startDate()).isEqualTo(TODAY);
		assertThat(replay.vehicle().revision()).isEqualTo(1);
		assertThat(jdbc.queryForObject("select count(*) from visitor_vehicle_commands where vehicle_id=?",
		    Integer.class, request.requestId())).isEqualTo(1);
	}

	@Test
	void futureReservationsCanMoveBeforeStartAndActiveVisitsKeepOriginalFirstDay() {
		var created = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "123가4567", unit.getId(), TODAY.plusDays(3), 2));
		assertThat(created.vehicle().status()).isEqualTo(VisitStatus.SCHEDULED);
		var changed = service.update(actor, property.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 1L, "123가4567", unit.getId(), TODAY.plusDays(1), 4));
		assertThat(changed.vehicle().startDate()).isEqualTo(TODAY.plusDays(1));
		clock.advance(Duration.ofDays(2));
		assertThatThrownBy(() -> service.update(actor, property.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 2L, "123가4567", unit.getId(), TODAY.plusDays(2), 4)))
		    .isInstanceOf(IllegalArgumentException.class);
		service.update(actor, property.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 2L, "123가4567", unit.getId(), TODAY.plusDays(1), 5));
		assertThat(service.get(actor, property.getId(), created.vehicle().id()).revision()).isEqualTo(3);
		assertThatThrownBy(() -> service.update(actor, property.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 2L, "123가4567", unit.getId(), TODAY.plusDays(1), 5)))
		    .hasMessage("VEHICLE_VERSION_CONFLICT");
	}

	@Test
	void rejectsPastAndOutOfRangeDurationsWithoutLeavingPartialRecords() {
		for (var request : List.of(save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY.minusDays(1), 1),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 0),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 366))) {
			assertThatThrownBy(() -> service.register(actor, property.getId(), request))
			    .isInstanceOf(IllegalArgumentException.class);
			assertThat(jdbc.queryForObject("select count(*) from visitor_vehicle_commands where id=?", Integer.class,
			    request.requestId())).isZero();
		}
		var maximum = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 365));
		assertThatThrownBy(() -> service.extend(actor, property.getId(), maximum.vehicle().id(), extend(1, 1)))
		    .isInstanceOf(IllegalArgumentException.class);
		assertThat(service.get(actor, property.getId(), maximum.vehicle().id()).revision()).isEqualTo(1);
	}

	@Test
	void duplicateWindowsAreBlockedButAdjacentVisitsOtherPropertiesAndResidentVehiclesAreIndependent() {
		service.register(actor, property.getId(), save(UUID.randomUUID(), null, "ab 123", unit.getId(), TODAY, 3));
		assertThatThrownBy(() -> service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "AB123", unit.getId(), TODAY.plusDays(2), 2)))
		    .hasMessage("VISITOR_VEHICLE_PERIOD_OVERLAP");
		service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "AB123", unit.getId(), TODAY.plusDays(3), 1));
		residentVehicles.register(actor, property.getId(),
		    new VehicleRequests.Save(UUID.randomUUID(), null, "AB123", unit.getId(), null, null, null, null));
		var other = properties.saveAndFlush(Property.create("다른 방문 대상", "주소", null, null, false, now()));
		member(other.getId(), actor, "MANAGER");
		var otherUnit = units.saveAndFlush(Unit.create(other, null, "201", null, 2, UnitStatus.ACTIVE, now()));
		service.register(actor, other.getId(), save(UUID.randomUUID(), null, "AB123", otherUnit.getId(), TODAY, 3));
	}

	@Test
	void extensionRetriesNeverAddDaysTwiceAndCommandsRecordPeriodChangesWithoutRawText() {
		var vehicle = service
		    .register(actor, property.getId(), save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 2))
		    .vehicle();
		var extension = extend(1, 3);
		var changed = service.extend(actor, property.getId(), vehicle.id(), extension);
		assertThat(changed.vehicle().allowedDays()).isEqualTo(5);
		var release = new VehicleRequests.Release(UUID.randomUUID(), 2L);
		service.release(actor, property.getId(), vehicle.id(), release);
		var replay = service.extend(actor, property.getId(), vehicle.id(), extension);
		assertThat(replay.replayed()).isTrue();
		assertThat(replay.appliedRevision()).isEqualTo(2);
		assertThat(replay.vehicle().status()).isEqualTo(VisitStatus.RELEASED);
		assertThat(replay.vehicle().allowedDays()).isEqualTo(5);
		assertThatThrownBy(() -> service.extend(actor, property.getId(), vehicle.id(),
		    new VisitorVehicleRequests.Extend(extension.requestId(), 1L, 4))).hasMessage("VEHICLE_REQUEST_CONFLICT");
		Map<String, Object> audit = jdbc.queryForMap("select * from visitor_vehicle_commands where id=?",
		    extension.requestId());
		assertThat(audit.get("previous_allowed_days")).isEqualTo(2);
		assertThat(audit.get("applied_allowed_days")).isEqualTo(5);
		assertThat(audit.values().toString()).doesNotContain("12가3456", "방문 메모");
		Map<String, Object> source = jdbc.queryForMap("select * from visitor_vehicles where id=?", vehicle.id());
		assertThat(source.get("plate_encrypted").toString()).doesNotContain("12가3456");
		assertThat(source.get("memo_encrypted").toString()).doesNotContain("방문 메모");
		assertThatThrownBy(() -> service.extend(actor, property.getId(), vehicle.id(), extend(3, 1)))
		    .hasMessage("VISITOR_VEHICLE_RELEASED");
	}

	@Test
	void expiredVisitsCannotChangeOrExtendAndNewRegistrationUsesNewIdentity() {
		var vehicle = service
		    .register(actor, property.getId(), save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 1))
		    .vehicle();
		clock.advance(Duration.ofDays(1));
		assertThatThrownBy(() -> service.extend(actor, property.getId(), vehicle.id(), extend(1, 1)))
		    .hasMessage("VISITOR_VEHICLE_EXPIRED");
		assertThatThrownBy(() -> service.update(actor, property.getId(), vehicle.id(),
		    save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), TODAY, 2))).hasMessage("VISITOR_VEHICLE_EXPIRED");
		assertThatThrownBy(() -> service.release(actor, property.getId(), vehicle.id(),
		    new VehicleRequests.Release(UUID.randomUUID(), 1L))).hasMessage("VISITOR_VEHICLE_EXPIRED");
		var next = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, 1));
		assertThat(next.vehicle().id()).isNotEqualTo(vehicle.id());
	}

	@Test
	void authorityAndUnitOwnershipAreCheckedForReadsWritesAndReplays() {
		UUID manager = users.saveAndFlush(User.create("동대표", null)).getId();
		member(property.getId(), manager, "MANAGER");
		var request = save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 1);
		var vehicle = service.register(manager, property.getId(), request).vehicle();
		assertThatThrownBy(() -> service.register(actor, property.getId(), request))
		    .hasMessage("VEHICLE_REQUEST_CONFLICT");
		UUID resident = users.saveAndFlush(User.create("주민 계정", null)).getId();
		member(property.getId(), resident, "RESIDENT");
		assertThatThrownBy(() -> service.get(resident, property.getId(), vehicle.id()))
		    .isInstanceOf(AuthException.class);
		assertThatThrownBy(() -> service.list(resident, property.getId(), null, null, 0, 20))
		    .isInstanceOf(AuthException.class);
		assertThatThrownBy(() -> service.register(resident, property.getId(),
		    save(UUID.randomUUID(), null, "12가9999", unit.getId(), TODAY, 1))).isInstanceOf(AuthException.class);
		var other = properties.saveAndFlush(Property.create("외부 대상", "주소", null, null, false, now()));
		member(other.getId(), actor, "ADMIN");
		assertThatThrownBy(() -> service.get(actor, other.getId(), vehicle.id()))
		    .hasMessage("VISITOR_VEHICLE_NOT_FOUND");
		assertThatThrownBy(() -> service.register(actor, other.getId(),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 1))).hasMessage("INVALID_VEHICLE_TARGET");
		jdbc.update("update property_members set ended_at=now() where property_id=? and user_id=?", property.getId(),
		    manager);
		assertThatThrownBy(() -> service.register(manager, property.getId(), request))
		    .isInstanceOf(AuthException.class);
	}

	@Test
	void deletedAffiliationsNeedReviewAndRemainReleasable() {
		var vehicle = service
		    .register(actor, property.getId(), save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 2))
		    .vehicle();
		jdbc.update("update units set deleted_at=now() where id=?", unit.getId());
		assertThat(service.get(actor, property.getId(), vehicle.id()).needsReview()).isTrue();
		assertThatThrownBy(() -> service.extend(actor, property.getId(), vehicle.id(), extend(1, 1)))
		    .hasMessage("INVALID_VEHICLE_TARGET");
		service.release(actor, property.getId(), vehicle.id(), new VehicleRequests.Release(UUID.randomUUID(), 1L));
		var replacement = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "12가3456", newUnit("102").getId(), TODAY, 2));
		assertThat(replacement.vehicle().needsReview()).isFalse();
	}

	@Test
	void listMatchesCalculatedStatesAndSupportsBuildingAndNoBuildingProperties() {
		var current = service
		    .register(actor, property.getId(), save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 1))
		    .vehicle();
		service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "99가0001", unit.getId(), TODAY.plusDays(2), 1));
		var released = service
		    .register(actor, property.getId(), save(UUID.randomUUID(), null, "99가0002", unit.getId(), TODAY, 1))
		    .vehicle();
		service.release(actor, property.getId(), released.id(), new VehicleRequests.Release(UUID.randomUUID(), 1L));
		clock.advance(Duration.ofDays(1));
		assertThat(service.list(actor, property.getId(), null, null, 0, 1).totalElements()).isEqualTo(3);
		for (VisitStatus status : List.of(VisitStatus.EXPIRED, VisitStatus.SCHEDULED, VisitStatus.RELEASED)) {
			var page = service.list(actor, property.getId(), null, status, 0, 20);
			assertThat(page.items()).hasSize(1).allMatch(item -> item.status() == status);
		}
		assertThat(service.list(actor, property.getId(), UUID.randomUUID(), null, 0, 20).items()).isEmpty();
		assertThatThrownBy(() -> service.list(actor, property.getId(), null, null, -1, 20))
		    .isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.list(actor, property.getId(), null, null, 0, 101))
		    .isInstanceOf(IllegalArgumentException.class);
		var withBuildings = properties.saveAndFlush(Property.create("동 구분 대상", "주소", null, null, true, now()));
		member(withBuildings.getId(), actor, "ADMIN");
		var building = buildings.saveAndFlush(Building.create(withBuildings, "2", 0, now()));
		var apartment = units
		    .saveAndFlush(Unit.create(withBuildings, building, "201", null, 2, UnitStatus.ACTIVE, now()));
		var linked = service.register(actor, withBuildings.getId(),
		    save(UUID.randomUUID(), null, "12가3456", apartment.getId(), null, 1));
		assertThat(linked.vehicle().buildingName()).isEqualTo("2동");
		jdbc.update("update buildings set deleted_at=now() where id=?", building.getId());
		assertThat(service.get(actor, withBuildings.getId(), linked.vehicle().id()).needsReview()).isTrue();
		assertThat(service.get(actor, property.getId(), current.id()).buildingId()).isNull();
	}

	@Test
	void concurrentRegistrationAndExtensionCannotCreateOverlappingWindows() throws Exception {
		var request = save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 1);
		List<Object> same = race(() -> service.register(actor, property.getId(), request),
		    () -> service.register(actor, property.getId(), request));
		assertThat(same).allMatch(VisitorVehicleMutationResponse.class::isInstance);
		assertThat(same.stream().map(VisitorVehicleMutationResponse.class::cast)
		    .filter(VisitorVehicleMutationResponse::replayed).count()).isEqualTo(1);
		List<Object> duplicate = race(
		    () -> service.register(actor, property.getId(),
		        save(UUID.randomUUID(), null, "99가9999", unit.getId(), TODAY, 2)),
		    () -> service.register(actor, property.getId(),
		        save(UUID.randomUUID(), null, "99가9999", unit.getId(), TODAY, 2)));
		assertThat(duplicate.stream().filter(VisitorVehicleMutationResponse.class::isInstance).count()).isEqualTo(1);
		assertThat(duplicate.stream().filter(VehicleException.class::isInstance).count()).isEqualTo(1);
		List<Object> competing = race(() -> service.extend(actor, property.getId(), request.requestId(), extend(1, 2)),
		    () -> service.register(actor, property.getId(),
		        save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY.plusDays(1), 1)));
		assertThat(competing.stream().filter(VisitorVehicleMutationResponse.class::isInstance).count()).isEqualTo(1);
		assertThat(competing.stream().filter(VehicleException.class::isInstance).count()).isEqualTo(1);
	}

	@Test
	void concurrentUpdateExtensionAndReleaseOfTheSameRequestApplyOnlyOnce() throws Exception {
		var vehicle = service
		    .register(actor, property.getId(), save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 2))
		    .vehicle();
		var update = save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), TODAY, 3);
		assertReplayedOnce(race(() -> service.update(actor, property.getId(), vehicle.id(), update),
		    () -> service.update(actor, property.getId(), vehicle.id(), update)));
		var extension = extend(2, 1);
		assertReplayedOnce(race(() -> service.extend(actor, property.getId(), vehicle.id(), extension),
		    () -> service.extend(actor, property.getId(), vehicle.id(), extension)));
		var release = new VehicleRequests.Release(UUID.randomUUID(), 3L);
		assertReplayedOnce(race(() -> service.release(actor, property.getId(), vehicle.id(), release),
		    () -> service.release(actor, property.getId(), vehicle.id(), release)));
		assertThat(service.get(actor, property.getId(), vehicle.id()).revision()).isEqualTo(4);
		assertThatThrownBy(() -> service.release(actor, property.getId(), vehicle.id(),
		    new VehicleRequests.Release(update.requestId(), 1L))).hasMessage("VEHICLE_REQUEST_CONFLICT");
	}

	@Test
	void rollbackRemovesTheCommandAndAllowsTheSameRegistrationAndExtensionRetry() {
		var request = save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, 2);
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			service.register(actor, property.getId(), request);
			tx.setRollbackOnly();
		});
		assertThat(jdbc.queryForObject("select count(*) from visitor_vehicle_commands where id=?", Integer.class,
		    request.requestId())).isZero();
		assertThat(service.register(actor, property.getId(), request).replayed()).isFalse();
		var extension = extend(1, 2);
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			service.extend(actor, property.getId(), request.requestId(), extension);
			tx.setRollbackOnly();
		});
		assertThat(service.get(actor, property.getId(), request.requestId()).allowedDays()).isEqualTo(2);
		assertThat(service.extend(actor, property.getId(), request.requestId(), extension).replayed()).isFalse();
		assertThat(service.get(actor, property.getId(), request.requestId()).allowedDays()).isEqualTo(4);
	}

	@Test
	void databaseExclusionAndForeignKeysProtectDirectConcurrentWritesWithoutServiceLocks() throws Exception {
		var original = service
		    .register(actor, property.getId(), save(UUID.randomUUID(), null, "12가3456", unit.getId(), TODAY, 1))
		    .vehicle();
		String copy = "insert into visitor_vehicles(id,property_id,unit_id,plate_encrypted,plate_hmac,start_date,allowed_days,revision,created_at,updated_at,created_by,updated_by) select ?,property_id,unit_id,plate_encrypted,plate_hmac,cast(? as date),1,1,created_at,updated_at,created_by,updated_by from visitor_vehicles where id=?";
		List<Object> results = raceSql(() -> jdbc.update(copy, UUID.randomUUID(), TODAY.plusDays(1), original.id()),
		    () -> jdbc.update(copy, UUID.randomUUID(), TODAY.plusDays(1), original.id()));
		assertThat(results.stream().filter(Integer.class::isInstance).count()).isEqualTo(1);
		assertThat(results.stream().filter(DataIntegrityViolationException.class::isInstance).count()).isEqualTo(1);
		assertThatThrownBy(() -> jdbc.update("update visitor_vehicles set allowed_days=366 where id=?", original.id()))
		    .isInstanceOf(DataIntegrityViolationException.class);
		var other = properties.saveAndFlush(Property.create("외부 세대", "주소", null, null, false, now()));
		var foreignUnit = units.saveAndFlush(Unit.create(other, null, "301", null, 3, UnitStatus.ACTIVE, now()));
		assertThatThrownBy(
		    () -> jdbc.update("update visitor_vehicles set unit_id=? where id=?", foreignUnit.getId(), original.id()))
		    .isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void upgradesPriorVehicleSchemaWithoutChangingExistingResidentVehicleOrUnitRecords() {
		var vehicle = residentVehicles.register(actor, property.getId(),
		    new VehicleRequests.Save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, null, null, null));
		String schema = "visitor_upgrade_" + UUID.randomUUID().toString().replace("-", "");
		Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "").schemas(schema).defaultSchema(schema)
		    .target("20261129022806").load().migrate();
		for (String table : List.of("users", "properties", "buildings", "units", "residents", "unit_residents",
		    "resident_vehicles", "resident_vehicle_commands")) {
			jdbc.execute("insert into " + schema + "." + table + " select * from public." + table);
		}
		List<Map<String, Object>> before = jdbc
		    .queryForList("select * from " + schema + ".resident_vehicles order by id");
		Flyway upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "").schemas(schema)
		    .defaultSchema(schema).target("20261129033123").load();
		assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
		upgraded.validate();
		assertThat(jdbc.queryForList("select * from " + schema + ".resident_vehicles order by id")).isEqualTo(before);
		assertThat(jdbc.queryForObject("select count(*) from " + schema + ".visitor_vehicles", Integer.class)).isZero();
		assertThat(residentVehicles.get(actor, property.getId(), vehicle.vehicle().id()).revision()).isEqualTo(1);
	}

	private List<Object> race(Callable<?> first, Callable<?> second) throws Exception {
		return runRace(first, second, false);
	}

	private List<Object> raceSql(Callable<?> first, Callable<?> second) throws Exception {
		return runRace(first, second, true);
	}

	private List<Object> runRace(Callable<?> first, Callable<?> second, boolean sql) throws Exception {
		try (var executor = Executors.newFixedThreadPool(2)) {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Object>> results = new ArrayList<>();
			for (Callable<?> task : List.of(first, second)) {
				results.add(executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					try {
						return task.call();
					} catch (VehicleException exception) {
						if (sql)
							throw exception;
						return exception;
					} catch (DataIntegrityViolationException exception) {
						if (!sql)
							throw exception;
						return exception;
					}
				}));
			}
			start.countDown();
			List<Object> values = new ArrayList<>();
			for (Future<Object> result : results)
				values.add(result.get(20, TimeUnit.SECONDS));
			return values;
		}
	}

	private void assertReplayedOnce(List<Object> results) {
		assertThat(results).allMatch(VisitorVehicleMutationResponse.class::isInstance);
		assertThat(results.stream().map(VisitorVehicleMutationResponse.class::cast)
		    .filter(VisitorVehicleMutationResponse::replayed).count()).isEqualTo(1);
	}

	private Unit newUnit(String number) {
		return units.saveAndFlush(Unit.create(property, null, number, null, 1, UnitStatus.ACTIVE, now()));
	}

	private void member(UUID target, UUID user, String role) {
		jdbc.update(
		    "insert into property_members(id,property_id,user_id,role,status,joined_at,created_at,updated_at) values (?,?,?,?,'ACTIVE',now(),now(),now())",
		    UUID.randomUUID(), target, user, role);
	}

	private OffsetDateTime now() {
		return OffsetDateTime.now(clock);
	}

	private VisitorVehicleRequests.Save save(UUID id, Long revision, String plate, UUID unit, LocalDate start,
	    int days) {
		return new VisitorVehicleRequests.Save(id, revision, plate, unit, start, days, null, null, "방문 메모");
	}

	private VisitorVehicleRequests.Extend extend(long revision, int days) {
		return new VisitorVehicleRequests.Extend(UUID.randomUUID(), revision, days);
	}

	@TestConfiguration
	static class Beans {
		@Bean
		MutableClock clock() {
			return new MutableClock(NOW);
		}

		@Bean
		PaymentTextSecurity security() {
			var random = new SecureRandom();
			byte[] encryption = new byte[32];
			byte[] hmac = new byte[32];
			random.nextBytes(encryption);
			random.nextBytes(hmac);
			return new PaymentTextSecurity(
			    new AccountSecurityProperties("v1", Map.of("v1", Base64.getEncoder().encodeToString(encryption)),
			        Base64.getEncoder().encodeToString(hmac)));
		}
	}
}
