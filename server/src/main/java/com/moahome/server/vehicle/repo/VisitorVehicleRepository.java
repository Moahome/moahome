package com.moahome.server.vehicle.repo;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import com.moahome.server.vehicle.domain.VisitorVehicle;

public interface VisitorVehicleRepository extends JpaRepository<VisitorVehicle, UUID> {
	Optional<VisitorVehicle> findByIdAndPropertyId(UUID id, UUID propertyId);

	String FILTER = """
		v.property_id=:property and (cast(:unit as uuid) is null or v.unit_id=cast(:unit as uuid))
		and (:status='' or (:status='RELEASED' and v.released_at is not null)
		or (v.released_at is null and (
		(:status='SCHEDULED' and v.start_date>cast(:today as date))
		or (:status='ACTIVE' and v.start_date<=cast(:today as date) and v.start_date+v.allowed_days>cast(:today as date))
		or (:status='EXPIRED' and v.start_date+v.allowed_days<=cast(:today as date)))))
		""";

	/** 목록·건수에 같은 한국 날짜를 전달해 자정 경계에서도 응답 상태와 필터가 일치하게 합니다. */
	@Query(value = "select v.* from visitor_vehicles v where " + FILTER
	    + " order by v.created_at desc,v.id desc", countQuery = "select count(*) from visitor_vehicles v where "
	        + FILTER, nativeQuery = true)
	Page<VisitorVehicle> findPage(UUID property, UUID unit, String status, LocalDate today, Pageable pageable);

	/** 해제되지 않은 방문끼리만 마지막 날 다음 자정까지의 구간 겹침을 검사합니다. */
	@Query(value = """
		select exists(select 1 from visitor_vehicles where property_id=:property and plate_hmac=:hash
		and id<>:id and released_at is null and start_date<cast(:endExclusive as date)
		and start_date+allowed_days>cast(:start as date))
		""", nativeQuery = true)
	boolean overlaps(UUID property, String hash, UUID id, LocalDate start, LocalDate endExclusive);
}
