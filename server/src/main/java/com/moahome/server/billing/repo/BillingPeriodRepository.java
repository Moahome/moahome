package com.moahome.server.billing.repo;

import java.time.LocalDate;
import java.util.*;
import com.moahome.server.billing.domain.BillingPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface BillingPeriodRepository extends JpaRepository<BillingPeriod, UUID> {
	Optional<BillingPeriod> findByPropertyIdAndBillingYearAndBillingMonth(UUID propertyId, short year, short month);

	List<BillingPeriod> findByPropertyIdOrderByBillingYearDescBillingMonthDesc(UUID propertyId);

	@Query(value = "select latest_closed_settlement_month(:propertyId)", nativeQuery = true)
	Optional<LocalDate> latestClosedSettlement(UUID propertyId);
}
