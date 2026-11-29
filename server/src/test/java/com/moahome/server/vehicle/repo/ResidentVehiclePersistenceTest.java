package com.moahome.server.vehicle.repo;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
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
import com.moahome.server.common.security.PaymentTextSecurity;
import com.moahome.server.config.AccountSecurityProperties;
import com.moahome.server.property.domain.*;
import com.moahome.server.property.repo.*;
import com.moahome.server.property.service.ManagementAccessService;
import com.moahome.server.user.domain.User;
import com.moahome.server.user.repo.UserRepository;
import com.moahome.server.user.service.UserService;
import com.moahome.server.user.support.PostgresTestServer;
import com.moahome.server.vehicle.domain.ResidentVehicle;
import com.moahome.server.vehicle.dto.*;
import com.moahome.server.vehicle.exception.VehicleException;
import com.moahome.server.vehicle.service.ResidentVehicleService;
import com.moahome.server.vehicle.service.VehicleWriteAccess;
import com.moahome.server.vehicle.service.VehicleRequestFingerprint;
import static org.assertj.core.api.Assertions.*;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(FlywayAutoConfiguration.class)
@Import({VehicleWriteAccess.class, VehicleRequestFingerprint.class, ResidentVehicleService.class,
        ManagementAccessService.class, UserService.class, ResidentVehiclePersistenceTest.Beans.class})
@ActiveProfiles("database-test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ResidentVehiclePersistenceTest {
	private static final PostgresTestServer POSTGRES = new PostgresTestServer();

	private static final OffsetDateTime AT = OffsetDateTime.parse("2026-11-29T01:00:00Z");

	@Autowired
	ResidentVehicleService service;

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
		actor = users.saveAndFlush(User.create("차량 관리자", null)).getId();
		property = properties.saveAndFlush(Property.create("차량 대상", "주소", null, null, false, AT));
		member(property.getId(), actor, "ADMIN");
		unit = units.saveAndFlush(Unit.create(property, null, "101", null, 1, UnitStatus.ACTIVE, AT));
	}

	@Test
	void registersListsEditsAndReleasesWithoutResidentOrPhone() {
		var created = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "123 가 4567", unit.getId(), null, "메모"));
		assertThat(created.vehicle().plateNumber()).isEqualTo("123가4567");
		assertThat(created.vehicle().residentId()).isNull();
		assertThat(created.vehicle().needsReview()).isFalse();
		assertThat(
		    service.list(actor, property.getId(), unit.getId(), ResidentVehicle.Status.ACTIVE, 0, 20).totalElements())
		    .isEqualTo(1);
		var update = save(UUID.randomUUID(), 1L, "123가4568", unit.getId(), null, "수정 메모");
		var edited = service.update(actor, property.getId(), created.vehicle().id(), update);
		assertThat(edited.appliedRevision()).isEqualTo(2);
		assertThat(edited.vehicle().memo()).isEqualTo("수정 메모");
		var release = new VehicleRequests.Release(UUID.randomUUID(), 2L);
		var released = service.release(actor, property.getId(), created.vehicle().id(), release);
		assertThat(released.vehicle().status()).isEqualTo(ResidentVehicle.Status.RELEASED);
		assertThat(service.release(actor, property.getId(), created.vehicle().id(), release).replayed()).isTrue();
		assertThat(service.list(actor, property.getId(), null, ResidentVehicle.Status.ACTIVE, 0, 20).items()).isEmpty();
		assertThat(service.list(actor, property.getId(), null, ResidentVehicle.Status.RELEASED, 0, 20).totalElements())
		    .isEqualTo(1);
		assertThat(service.update(actor, property.getId(), created.vehicle().id(), update).vehicle().status())
		    .isEqualTo(ResidentVehicle.Status.RELEASED);
		assertThatThrownBy(() -> service.update(actor, property.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 3L, "123가4568", unit.getId(), null, null))).hasMessage("VEHICLE_RELEASED");
		// 원문과 감사 자료를 분리하며 실제 등록·정정·해제만 한 번씩 남깁니다.
		Map<String, Object> stored = jdbc.queryForMap("select * from resident_vehicles where id=?",
		    created.vehicle().id());
		assertThat(stored.get("plate_encrypted").toString()).doesNotContain("123가4568");
		assertThat(stored.get("memo_encrypted").toString()).doesNotContain("수정 메모");
		assertThat(jdbc.queryForObject("select count(*) from resident_vehicle_commands where vehicle_id=?",
		    Integer.class, created.vehicle().id())).isEqualTo(3);
	}

	@Test
	void retriesAfterLostResponseReturnCurrentStateAndRejectDifferentBodyIncludingInternalSpaces() {
		var request = save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, "a b");
		var created = service.register(actor, property.getId(), request);
		service.update(actor, property.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), null, "changed"));
		var replay = service.register(actor, property.getId(), request);
		assertThat(replay.replayed()).isTrue();
		assertThat(replay.appliedRevision()).isEqualTo(1);
		assertThat(replay.vehicle().revision()).isEqualTo(2);
		assertThat(replay.vehicle().memo()).isEqualTo("changed");
		assertThatThrownBy(() -> service.register(actor, property.getId(),
		    save(request.requestId(), null, "12가3456", unit.getId(), null, "ab")))
		    .hasMessage("VEHICLE_REQUEST_CONFLICT");
		UUID manager = users.saveAndFlush(User.create("동대표", null)).getId();
		member(property.getId(), manager, "MANAGER");
		assertThatThrownBy(() -> service.register(manager, property.getId(), request))
		    .hasMessage("VEHICLE_REQUEST_CONFLICT");
		jdbc.update("update property_members set ended_at=now() where property_id=? and user_id=?", property.getId(),
		    actor);
		assertThatThrownBy(() -> service.register(actor, property.getId(), request)).isInstanceOf(AuthException.class);
	}

	@Test
	void blocksNormalizedDuplicatesButAllowsSeveralVehiclesPerUnitAndSamePlateAfterRelease() {
		var first = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "ab 123", unit.getId(), null, null));
		assertThatThrownBy(() -> service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "AB123", unit.getId(), null, null))).hasMessage("VEHICLE_PLATE_DUPLICATE");
		service.register(actor, property.getId(), save(UUID.randomUUID(), null, "AB124", unit.getId(), null, null));
		service.release(actor, property.getId(), first.vehicle().id(),
		    new VehicleRequests.Release(UUID.randomUUID(), 1L));
		service.register(actor, property.getId(), save(UUID.randomUUID(), null, "AB123", unit.getId(), null, null));
		assertThat(service.list(actor, property.getId(), null, ResidentVehicle.Status.ACTIVE, 0, 20).totalElements())
		    .isEqualTo(2);
	}

	@Test
	void managerCanManageVehiclesAndForeignOrResidentAccessIsDenied() {
		UUID manager = users.saveAndFlush(User.create("동대표", null)).getId();
		member(property.getId(), manager, "MANAGER");
		var created = service.register(manager, property.getId(),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, null));
		service.update(manager, property.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), null, null));
		service.release(manager, property.getId(), created.vehicle().id(),
		    new VehicleRequests.Release(UUID.randomUUID(), 2L));
		UUID resident = users.saveAndFlush(User.create("주민 계정", null)).getId();
		member(property.getId(), resident, "RESIDENT");
		assertThatThrownBy(() -> service.list(resident, property.getId(), null, ResidentVehicle.Status.ACTIVE, 0, 20))
		    .isInstanceOf(AuthException.class);
		assertThatThrownBy(() -> service.register(resident, property.getId(),
		    save(UUID.randomUUID(), null, "99가0000", unit.getId(), null, null))).isInstanceOf(AuthException.class);
		var other = properties.saveAndFlush(Property.create("다른 대상", "주소", null, null, false, AT));
		assertThatThrownBy(() -> service.get(actor, other.getId(), created.vehicle().id()))
		    .isInstanceOf(AuthException.class);
		member(other.getId(), actor, "ADMIN");
		assertThatThrownBy(() -> service.get(actor, other.getId(), created.vehicle().id()))
		    .hasMessage("VEHICLE_NOT_FOUND");
		assertThatThrownBy(() -> service.register(actor, other.getId(),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, null))).hasMessage("INVALID_VEHICLE_TARGET");
		var otherUnit = units.saveAndFlush(Unit.create(other, null, "201", null, 2, UnitStatus.ACTIVE, AT));
		service.register(actor, other.getId(), save(UUID.randomUUID(), null, "12가3456", otherUnit.getId(), null, null));
	}

	@Test
	void residentMustBelongToSelectedUnitAndOldAffiliationNeverReconnectsAutomatically() {
		UUID resident = resident(unit);
		var created = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), resident, null));
		assertThat(created.vehicle().residentName()).isEqualTo("차량 주민");
		var next = units.saveAndFlush(Unit.create(property, null, "102", null, 1, UnitStatus.ACTIVE, AT));
		assertThatThrownBy(() -> service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "12가9999", next.getId(), resident, null)))
		    .hasMessage("INVALID_VEHICLE_TARGET");
		jdbc.update("update unit_residents set status='MOVED_OUT' where resident_id=?", resident);
		jdbc.update(
		    "insert into unit_residents(id,property_id,unit_id,resident_id,relation_type,is_household_rep,status,created_at,updated_at) values (?,?,?,?,'FAMILY',false,'ACTIVE',now(),now())",
		    UUID.randomUUID(), property.getId(), unit.getId(), resident);
		var stale = service.get(actor, property.getId(), created.vehicle().id());
		assertThat(stale.needsReview()).isTrue();
		assertThat(stale.residentId()).isNull();
		assertThat(stale.residentName()).isNull();
		// 다시 같은 세대에 입주해도 명시적으로 새 관계를 선택하기 전에는 연결하지 않습니다.
		var repaired = service.update(actor, property.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), resident, null));
		assertThat(repaired.vehicle().needsReview()).isFalse();
		jdbc.update("update residents set deleted_at=now() where id=?", resident);
		assertThat(service.get(actor, property.getId(), created.vehicle().id()).residentName()).isNull();
		service.release(actor, property.getId(), created.vehicle().id(),
		    new VehicleRequests.Release(UUID.randomUUID(), 2L));
	}

	@Test
	void deletedUnitsRemainReviewableAndReleasableButCannotReceiveNewRegistrations() {
		var created = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, null));
		jdbc.update("update units set deleted_at=now() where id=?", unit.getId());
		assertThat(service.get(actor, property.getId(), created.vehicle().id()).needsReview()).isTrue();
		assertThatThrownBy(() -> service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "12가9999", unit.getId(), null, null))).hasMessage("INVALID_VEHICLE_TARGET");
		service.release(actor, property.getId(), created.vehicle().id(),
		    new VehicleRequests.Release(UUID.randomUUID(), 1L));
	}

	@Test
	void buildingPropertiesRequireCurrentBuildingAndRejectStaleEdits() {
		var propertyWithBuilding = properties.saveAndFlush(Property.create("동 구분 대상", "주소", null, null, true, AT));
		member(propertyWithBuilding.getId(), actor, "ADMIN");
		var building = buildings.saveAndFlush(Building.create(propertyWithBuilding, "101", 0, AT));
		var apartment = units
		    .saveAndFlush(Unit.create(propertyWithBuilding, building, "101", null, 1, UnitStatus.ACTIVE, AT));
		var created = service.register(actor, propertyWithBuilding.getId(),
		    save(UUID.randomUUID(), null, "12가3456", apartment.getId(), null, null));
		assertThat(created.vehicle().buildingName()).isEqualTo("101동");
		service.update(actor, propertyWithBuilding.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 1L, "12가3456", apartment.getId(), null, null));
		assertThatThrownBy(() -> service.update(actor, propertyWithBuilding.getId(), created.vehicle().id(),
		    save(UUID.randomUUID(), 1L, "12가3456", apartment.getId(), null, "오래된 화면")))
		    .hasMessage("VEHICLE_VERSION_CONFLICT");
		jdbc.update("update buildings set deleted_at=now() where id=?", building.getId());
		assertThat(service.get(actor, propertyWithBuilding.getId(), created.vehicle().id()).needsReview()).isTrue();
	}

	@Test
	void sameConcurrentRequestCommitsOnceAndCompetingPlateCommitsOnce() throws Exception {
		var same = save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, null);
		List<Object> repeated = race(() -> service.register(actor, property.getId(), same),
		    () -> service.register(actor, property.getId(), same));
		assertThat(repeated).allMatch(VehicleMutationResponse.class::isInstance);
		assertThat(repeated.stream().map(VehicleMutationResponse.class::cast).filter(VehicleMutationResponse::replayed)
		    .count()).isEqualTo(1);
		List<Object> duplicate = race(
		    () -> service.register(actor, property.getId(),
		        save(UUID.randomUUID(), null, "99가9999", unit.getId(), null, null)),
		    () -> service.register(actor, property.getId(),
		        save(UUID.randomUUID(), null, "99가9999", unit.getId(), null, null)));
		assertThat(duplicate.stream().filter(VehicleMutationResponse.class::isInstance).count()).isEqualTo(1);
		assertThat(duplicate.stream().filter(VehicleException.class::isInstance).count()).isEqualTo(1);
		var vehicle = (VehicleMutationResponse) repeated.getFirst();
		List<Object> edits = race(
		    () -> service.update(actor, property.getId(), vehicle.vehicle().id(),
		        save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), null, "수정1")),
		    () -> service.update(actor, property.getId(), vehicle.vehicle().id(),
		        save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), null, "수정2")));
		assertThat(edits.stream().filter(VehicleMutationResponse.class::isInstance).count()).isEqualTo(1);
		assertThat(edits.stream().filter(VehicleException.class::isInstance).count()).isEqualTo(1);
	}

	@Test
	void concurrentIdenticalUpdatesAndReleasesApplyOnceAndReusingKeyForOtherActionFails() throws Exception {
		var vehicle = service
		    .register(actor, property.getId(), save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, null))
		    .vehicle();
		var update = save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), null, "변경");
		List<Object> updates = race(() -> service.update(actor, property.getId(), vehicle.id(), update),
		    () -> service.update(actor, property.getId(), vehicle.id(), update));
		assertThat(updates).allMatch(VehicleMutationResponse.class::isInstance);
		assertThat(
		    updates.stream().map(VehicleMutationResponse.class::cast).filter(VehicleMutationResponse::replayed).count())
		    .isEqualTo(1);
		var release = new VehicleRequests.Release(UUID.randomUUID(), 2L);
		List<Object> releases = race(() -> service.release(actor, property.getId(), vehicle.id(), release),
		    () -> service.release(actor, property.getId(), vehicle.id(), release));
		assertThat(releases).allMatch(VehicleMutationResponse.class::isInstance);
		assertThat(releases.stream().map(VehicleMutationResponse.class::cast).filter(VehicleMutationResponse::replayed)
		    .count()).isEqualTo(1);
		assertThatThrownBy(() -> service.release(actor, property.getId(), vehicle.id(),
		    new VehicleRequests.Release(update.requestId(), 2L))).hasMessage("VEHICLE_REQUEST_CONFLICT");
		assertThat(service.get(actor, property.getId(), vehicle.id()).revision()).isEqualTo(3);
	}

	@Test
	void rollbackRemovesVehicleAndCommandAndAllowsSafeRetry() {
		var request = save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, null);
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			service.register(actor, property.getId(), request);
			tx.setRollbackOnly();
		});
		assertThat(jdbc.queryForObject("select count(*) from resident_vehicles where id=?", Integer.class,
		    request.requestId())).isZero();
		assertThat(jdbc.queryForObject("select count(*) from resident_vehicle_commands where id=?", Integer.class,
		    request.requestId())).isZero();
		assertThat(service.register(actor, property.getId(), request).replayed()).isFalse();
		var update = save(UUID.randomUUID(), 1L, "12가3456", unit.getId(), null, "롤백 정정");
		new TransactionTemplate(transactions).executeWithoutResult(tx -> {
			service.update(actor, property.getId(), request.requestId(), update);
			tx.setRollbackOnly();
		});
		assertThat(service.get(actor, property.getId(), request.requestId()).revision()).isEqualTo(1);
		assertThat(service.update(actor, property.getId(), request.requestId(), update).replayed()).isFalse();
	}

	@Test
	void databaseEnforcesPlateAndPropertyIntegrityWithoutServiceLock() {
		var created = service.register(actor, property.getId(),
		    save(UUID.randomUUID(), null, "12가3456", unit.getId(), null, null));
		String copy = "insert into resident_vehicles(id,property_id,unit_id,plate_encrypted,plate_hmac,status,revision,created_at,updated_at,created_by,updated_by) select ?,property_id,unit_id,plate_encrypted,plate_hmac,'ACTIVE',1,created_at,updated_at,created_by,updated_by from resident_vehicles where id=?";
		assertThatThrownBy(() -> jdbc.update(copy, UUID.randomUUID(), created.vehicle().id()))
		    .isInstanceOf(DataIntegrityViolationException.class);
		var other = properties.saveAndFlush(Property.create("다른 대상", "주소", null, null, false, AT));
		var otherUnit = units.saveAndFlush(Unit.create(other, null, "201", null, 2, UnitStatus.ACTIVE, AT));
		assertThatThrownBy(() -> jdbc.update("update resident_vehicles set unit_id=? where id=?", otherUnit.getId(),
		    created.vehicle().id())).isInstanceOf(DataIntegrityViolationException.class);
		UUID resident = resident(unit);
		UUID relation = jdbc.queryForObject("select id from unit_residents where resident_id=?", UUID.class, resident);
		var next = units.saveAndFlush(Unit.create(property, null, "102", null, 1, UnitStatus.ACTIVE, AT));
		assertThatThrownBy(() -> jdbc.update("update resident_vehicles set unit_id=?,unit_resident_id=? where id=?",
		    next.getId(), relation, created.vehicle().id())).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void upgradesExistingSchemaWithoutChangingResidentOrUnitData() {
		String schema = "vehicle_upgrade_" + UUID.randomUUID().toString().replace("-", "");
		Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "").schemas(schema).defaultSchema(schema)
		    .target("20261127045535").load().migrate();
		UUID propertyId = UUID.randomUUID();
		UUID unitId = UUID.randomUUID();
		jdbc.update("insert into " + schema
		    + ".properties(id,name,address,has_buildings,status,created_at,updated_at) values (?,'이관 대상','주소',false,'ACTIVE',now(),now())",
		    propertyId);
		jdbc.update("insert into " + schema
		    + ".units(id,property_id,unit_number,status,created_at,updated_at) values (?,?,'101','ACTIVE',now(),now())",
		    unitId, propertyId);
		jdbc.update("insert into " + schema
		    + ".residents(id,property_id,name,status,created_at,updated_at) values (?,?,'기존 주민','ACTIVE',now(),now())",
		    UUID.randomUUID(), propertyId);
		List<Map<String, Object>> beforeUnits = jdbc.queryForList("select * from " + schema + ".units");
		List<Map<String, Object>> beforeResidents = jdbc.queryForList("select * from " + schema + ".residents");
		Flyway upgraded = Flyway.configure().dataSource(POSTGRES.jdbcUrl(), POSTGRES.username(), "").schemas(schema)
		    .defaultSchema(schema).load();
		upgraded.migrate();
		upgraded.validate();
		assertThat(jdbc.queryForList("select * from " + schema + ".units")).isEqualTo(beforeUnits);
		assertThat(jdbc.queryForList("select * from " + schema + ".residents")).isEqualTo(beforeResidents);
		assertThat(jdbc.queryForObject("select count(*) from " + schema + ".resident_vehicles", Integer.class))
		    .isZero();
	}

	private List<Object> race(Callable<?> first, Callable<?> second) throws Exception {
		try (var executor = Executors.newFixedThreadPool(2)) {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Object>> results = new ArrayList<>();
			for (Callable<?> task : List.of(first, second)) {
				results.add(executor.submit(() -> {
					start.await(10, TimeUnit.SECONDS);
					try {
						return task.call();
					} catch (VehicleException exception) {
						return exception;
					}
				}));
			}
			start.countDown();
			List<Object> values = new ArrayList<>();
			for (Future<Object> result : results) {
				values.add(result.get(20, TimeUnit.SECONDS));
			}
			return values;
		}
	}

	private void member(UUID target, UUID user, String role) {
		jdbc.update(
		    "insert into property_members(id,property_id,user_id,role,status,joined_at,created_at,updated_at) values (?,?,?,?,'ACTIVE',now(),now(),now())",
		    UUID.randomUUID(), target, user, role);
	}

	private UUID resident(Unit target) {
		UUID id = UUID.randomUUID();
		jdbc.update(
		    "insert into residents(id,property_id,name,status,created_at,updated_at) values (?,?,'차량 주민','ACTIVE',now(),now())",
		    id, property.getId());
		jdbc.update(
		    "insert into unit_residents(id,property_id,unit_id,resident_id,relation_type,is_household_rep,status,created_at,updated_at) values (?,?,?,?,'FAMILY',false,'ACTIVE',now(),now())",
		    UUID.randomUUID(), property.getId(), target.getId(), id);
		return id;
	}

	private VehicleRequests.Save save(UUID id, Long revision, String plate, UUID unit, UUID resident, String memo) {
		return new VehicleRequests.Save(id, revision, plate, unit, resident, null, null, memo);
	}

	@TestConfiguration
	static class Beans {
		@Bean
		Clock clock() {
			return Clock.systemUTC();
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
