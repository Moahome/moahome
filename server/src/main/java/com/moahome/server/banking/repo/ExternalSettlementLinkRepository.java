package com.moahome.server.banking.repo;

import java.util.*;
import com.moahome.server.banking.domain.ExternalSettlementLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ExternalSettlementLinkRepository extends JpaRepository<ExternalSettlementLink, UUID> {
	/** 부분 회수를 포함해 이미 연결된 외부 몫을 수정으로 유실하지 않습니다. */
	@Query("select count(l) > 0 from ExternalSettlementLink l where l.propertyId = ?1 and l.allocationId in "
	    + "(select a.id from ExpenseAllocation a where a.expenseId = ?2)")
	boolean hasRecovery(UUID property, UUID expenseId);

	List<ExternalSettlementLink> findByPropertyId(UUID propertyId);
}
