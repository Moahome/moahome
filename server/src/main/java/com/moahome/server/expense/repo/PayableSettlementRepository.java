package com.moahome.server.expense.repo;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import com.moahome.server.expense.domain.PayableSettlement;

public interface PayableSettlementRepository extends JpaRepository<PayableSettlement, UUID> {
	boolean existsByExpenseIdAndStatus(UUID expenseId, String status);

	List<PayableSettlement> findByPropertyId(UUID propertyId);
}
