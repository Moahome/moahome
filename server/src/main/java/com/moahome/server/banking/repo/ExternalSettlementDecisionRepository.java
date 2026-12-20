package com.moahome.server.banking.repo;

import java.util.*;
import com.moahome.server.banking.domain.ExternalSettlementDecision;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ExternalSettlementDecisionRepository extends JpaRepository<ExternalSettlementDecision, UUID> {
	/** 정산에서 제외한 몫은 새 배분 ID로 바뀌면 다시 정산되므로 먼저 복원해야 합니다. */
	@Query("select count(d) > 0 from ExternalSettlementDecision d where d.propertyId = ?1 and d.excluded = true "
	    + "and d.allocationId in (select a.id from ExpenseAllocation a where a.expenseId = ?2) "
	    + "and d.revision = (select max(r.revision) from ExternalSettlementDecision r where r.allocationId = d.allocationId)")
	boolean hasExcludedShare(UUID property, UUID expenseId);

	List<ExternalSettlementDecision> findByPropertyIdOrderByRevisionAsc(UUID propertyId);

	Optional<ExternalSettlementDecision> findFirstByPropertyIdAndAllocationIdOrderByRevisionDesc(UUID propertyId,
	    UUID allocationId);
}
