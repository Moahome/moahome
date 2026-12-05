package com.moahome.server.billing.service;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.moahome.server.billing.domain.*;
import com.moahome.server.billing.exception.BillingException;
import com.moahome.server.billing.dto.BankBillingImpact;
import com.moahome.server.billing.repo.*;
import com.moahome.server.payment.service.CumulativePaymentService;
import com.moahome.server.property.domain.*;
import com.moahome.server.property.repo.*;

@Service
public class BillingGenerationService {
	private final PropertyRepository properties;

	private final UnitRepository units;

	private final BuildingRepository buildings;

	private final BillingTemplates configurations;

	private final BillingPeriodRepository periods;

	private final ChargeRepository charges;

	private final ChargeItemRepository items;

	private final BillingAdditionRepository additions;

	private final FeeTemplateRepository templates;

	private final Clock clock;

	private final CumulativePaymentService cumulative;

	public BillingGenerationService(PropertyRepository properties, UnitRepository units, BuildingRepository buildings,
	    BillingTemplates configurations, BillingPeriodRepository periods, ChargeRepository charges,
	    ChargeItemRepository items, Clock clock,
	    CumulativePaymentService cumulative, BillingAdditionRepository additions,
	    FeeTemplateRepository templates) {
		this.properties = properties;
		this.units = units;
		this.buildings = buildings;
		this.configurations = configurations;
		this.periods = periods;
		this.charges = charges;
		this.items = items;
		this.clock = clock;
		this.cumulative = cumulative;
		this.additions = additions;
		this.templates = templates;
	}

	/** 저장과 같은 적용 설정·사용 중 세대 조건으로 누락 월의 부과액을 미리 확인합니다. */
	public BankBillingImpact.Month preview(UUID propertyId, YearMonth month) {
		var template = configurations.forInitialStart(configurations.versions(propertyId), month);
		List<FeeTemplateItem> sources = configurations.items(template);
		Set<UUID> activeBuildings = buildings.findByPropertyIdAndDeletedAtIsNullOrderBySortOrderAscNameAsc(propertyId)
		    .stream().map(Building::getId).collect(Collectors.toSet());
		int count = 0;
		BigDecimal amount = BigDecimal.ZERO;
		for (var unit : units.findByPropertyIdAndDeletedAtIsNull(propertyId)) {
			if (unit.getStatus() != UnitStatus.ACTIVE || unit.getDeletedAt() != null
			    || (unit.getBuildingId() != null && !activeBuildings.contains(unit.getBuildingId())))
				continue;
			amount = amount.add(configurations.applicableItems(template, sources, month, unit.getBuildingId())
			    .stream().map(FeeTemplateItem::getDefaultAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
			count++;
		}
		return new BankBillingImpact.Month(month.toString(), count, amount.toPlainString(),
		    template.getEffectiveFrom().isAfter(month.atDay(1)));
	}

	/** 월·관리대상별 독립 트랜잭션에서 생성·확정을 완료하고 같은 기간을 다시 생성하지 않습니다. */
	@Transactional
	public boolean generate(UUID propertyId, YearMonth month) {
		return generate(propertyId, month, false);
	}

	/** 초기 등록·명시적으로 동의한 통장 정정에 한해 과거 미설정 월에 등록 당시 기본 설정을 사용합니다. */
	@Transactional
	public boolean generateInitial(UUID propertyId, YearMonth month) {
		return generate(propertyId, month, true);
	}

	private boolean generate(UUID propertyId, YearMonth month, boolean initial) {
		// 세대 변경·기본 설정 저장과 같은 관리대상 잠금을 사용해 대상과 적용 설정을 일관되게 읽습니다.
		var property = properties.findForUnitUpdate(propertyId).orElse(null);
		var current = BillingCalendar.currentMonth(clock);
		if (property == null || property.getManagementStartedAt() == null
		    || property.getStatus() != PropertyStatus.ACTIVE || month.isBefore(BillingCalendar.firstMonth(property))
		    || month.isAfter(current))
			return false;
		// 자동 보충에서 잠긴 달에 누락 청구가 있어도 그 달은 건너뛰고 열린 달들의 부과를 계속합니다.
		if (!initial && month.isBefore(current) && periods.latestClosedSettlement(propertyId)
		    .filter(closed -> !month.atDay(1).isAfter(closed)).isPresent())
			return false;
		var existing = periods.findByPropertyIdAndBillingYearAndBillingMonth(propertyId, (short) month.getYear(),
		    (short) month.getMonthValue());
		if (existing.isPresent()) {
			if (!"ISSUED".equals(existing.get().getStatus()))
				throw new IllegalStateException("Incomplete billing period");
			return false;
		}
		var at = OffsetDateTime.now(clock);
		var period = periods.saveAndFlush(BillingPeriod.draft(propertyId, month, at));
		issueCharges(propertyId, period, units.findByPropertyIdAndDeletedAtIsNull(propertyId), at, initial);
		period.confirm(at);
		periods.flush();
		// 이전에 받은 선입금도 새 청구에 충당해 월이 바뀌어도 누적 부과·수납의 차이가 유지됩니다.
		cumulative.settle(propertyId, null);
		// 어느 저장 단계라도 실패하면 기간·모든 청구·항목을 함께 롤백해 다음 실행에서 안전하게 재시도합니다.
		return true;
	}

	/** 세대 추가와 같은 트랜잭션에서 당월 전액을 보충하며 기존 청구·다음 달 예약 설정은 변경하지 않습니다. */
	@Transactional
	public void addCurrentMonthUnits(UUID propertyId, Collection<UUID> unitIds) {
		if (unitIds.isEmpty())
			return;
		var property = properties.findForUnitUpdate(propertyId).orElseThrow();
		var month = BillingCalendar.currentMonth(clock);
		if (property.getManagementStartedAt() == null || month.isBefore(BillingCalendar.firstMonth(property)))
			return;
		// 아직 당월 기간이 없다면 현재 전체 세대로 한 번 생성합니다. 실패하면 세대 추가도 함께 롤백됩니다.
		if (generate(propertyId, month))
			return;
		var period = periods.findByPropertyIdAndBillingYearAndBillingMonth(propertyId, (short) month.getYear(),
		    (short) month.getMonthValue()).orElseThrow();
		synchronizeCurrentMonthTargets(propertyId, period);
		Set<UUID> charged = charges.findByBillingPeriodId(period.getId()).stream()
		    .filter(charge -> charge.getBillingAdditionId() == null).map(charge -> charge.getUnitId())
		    .collect(Collectors.toSet());
		List<Unit> additions = units.findByPropertyIdAndIdIn(propertyId, unitIds).stream()
		    .filter(unit -> unit.getDeletedAt() == null && !charged.contains(unit.getId())).toList();
		if (!additions.isEmpty())
			issueCharges(propertyId, period, additions, OffsetDateTime.now(clock));
		issueAdditions(propertyId, period);
		cumulative.settle(propertyId, null);
	}

	/** 당월 누락 청구·공실 제외·기존 삭제 누락을 복구하며 과거 월과 수동 취소는 유지합니다. */
	@Transactional
	public void supplementCurrentMonth(UUID propertyId) {
		var property = properties.findForUnitUpdate(propertyId).orElse(null);
		if (property == null || property.getStatus() != PropertyStatus.ACTIVE)
			return;
		var month = BillingCalendar.currentMonth(clock);
		periods.findByPropertyIdAndBillingYearAndBillingMonth(propertyId, (short) month.getYear(),
		    (short) month.getMonthValue()).ifPresent(period -> synchronizeCurrentMonthTargets(propertyId, period));
		List<UUID> currentUnits = units.findByPropertyIdAndDeletedAtIsNull(propertyId).stream()
		    .filter(unit -> unit.getStatus() == UnitStatus.ACTIVE).map(unit -> unit.getId()).toList();
		addCurrentMonthUnits(propertyId, currentUnits);
	}

	/** 삭제 시점의 한국시간 당월만 취소하며 이전 달 청구·항목과 재요청의 최초 취소 근거는 보존합니다. */
	@Transactional
	public void cancelCurrentMonthUnits(UUID actor, UUID propertyId, Collection<UUID> unitIds, OffsetDateTime at) {
		if (unitIds.isEmpty())
			return;
		properties.findForUnitUpdate(propertyId).orElseThrow();
		var month = YearMonth.from(at.atZoneSameInstant(BillingCalendar.ZONE));
		var period = periods.findByPropertyIdAndBillingYearAndBillingMonth(propertyId, (short) month.getYear(),
		    (short) month.getMonthValue());
		if (period.isEmpty())
			return;
		charges.findByBillingPeriodId(period.get().getId()).stream()
		    .filter(charge -> unitIds.contains(charge.getUnitId())
		        && ("ISSUED".equals(charge.getStatus()) || "EXCLUDED_VACANT".equals(charge.getStatus())))
		    .forEach(charge -> {
			    requireUnallocated(charge);
			    charge.cancelForUnitDeletion(actor, at);
		    });
		charges.flush();
	}

	/** 최초 자동 부과와 월중 추가 모두 사용 중 세대만 해당 월 적용 설정으로 부과하며 공실·비활성·삭제를 제외합니다. */
	private void issueCharges(UUID propertyId, BillingPeriod period, List<Unit> targets, OffsetDateTime at) {
		issueCharges(propertyId, period, targets, at, false);
	}

	private void issueCharges(UUID propertyId, BillingPeriod period, List<Unit> targets, OffsetDateTime at, boolean initial) {
		var template = initial ? configurations.forInitialStart(configurations.versions(propertyId), period.month())
		    : configurations.applicable(configurations.versions(propertyId), period.month());
		List<FeeTemplateItem> sources = configurations.items(template);
		Map<UUID, String> names = buildings.findByPropertyIdAndDeletedAtIsNullOrderBySortOrderAscNameAsc(propertyId)
		    .stream().collect(Collectors.toMap(building -> building.getId(), building -> building.getName()));
		List<Charge> headers = new ArrayList<>();
		List<ChargeItem> snapshots = new ArrayList<>();
		for (var unit : targets) {
			if (unit.getStatus() != UnitStatus.ACTIVE || unit.getDeletedAt() != null
			    || (unit.getBuildingId() != null && !names.containsKey(unit.getBuildingId())))
				continue;
			List<FeeTemplateItem> applicable = configurations.applicableItems(template, sources, period.month(),
			    unit.getBuildingId());
			var total = applicable.stream().map(item -> item.getDefaultAmount())
			    .reduce(BigDecimal.ZERO, (sum, next) -> sum.add(next));
			var charge = Charge.draft(period, unit, names.getOrDefault(unit.getBuildingId(), ""), total, at);
			charge.issue(at);
			headers.add(charge);
			applicable.forEach(source -> snapshots.add(ChargeItem.snapshot(charge, source, at)));
		}
		charges.saveAllAndFlush(headers);
		items.saveAllAndFlush(snapshots);
	}

	/** 재시도·월중 세대 추가에도 추가 부과별 미생성 세대만 발행하고 기존 청구·수납은 보존합니다. */
	private void issueAdditions(UUID propertyId, BillingPeriod period) {
		List<Charge> existing = charges.findByBillingPeriodId(period.getId());
		List<Unit> targets = units.findByPropertyIdAndDeletedAtIsNull(propertyId);
		Map<UUID, String> names = buildings.findByPropertyIdAndDeletedAtIsNullOrderBySortOrderAscNameAsc(propertyId)
		    .stream().collect(Collectors.toMap(building -> building.getId(), building -> building.getName()));
		for (var addition : additions.findByBillingPeriodIdOrderByCreatedAtAscIdAsc(period.getId())) {
			var template = templates.findById(addition.getTemplateId()).orElseThrow();
			List<FeeTemplateItem> sources = configurations.items(template);
			Set<UUID> issued = existing.stream().filter(charge -> addition.getId().equals(charge.getBillingAdditionId()))
			    .map(charge -> charge.getUnitId()).collect(Collectors.toSet());
			for (var unit : targets) {
				if (unit.getStatus() != UnitStatus.ACTIVE || issued.contains(unit.getId())
				    || (unit.getBuildingId() != null && !names.containsKey(unit.getBuildingId())))
					continue;
				List<FeeTemplateItem> applicable = sources.stream()
				    .filter(item -> template.getTemporaryMode() == BillingMode.ALL
				        || Objects.equals(item.getBuildingId(), unit.getBuildingId())).toList();
				if (applicable.isEmpty())
					continue;
				BigDecimal amount = applicable.stream().map(item -> item.getDefaultAmount())
				    .reduce(BigDecimal.ZERO, (sum, next) -> sum.add(next));
				BigDecimal combined = existing.stream().filter(charge -> unit.getId().equals(charge.getUnitId())
				    && "ISSUED".equals(charge.getStatus())).map(charge -> charge.getTotalAmount())
				    .reduce(amount, (sum, next) -> sum.add(next));
				if (combined.abs().compareTo(BigDecimal.valueOf(999_999_999_999_999L)) > 0)
					throw new IllegalArgumentException("Invalid additional billing total");
				var at = OffsetDateTime.now(clock);
				var charge = charges.saveAndFlush(Charge.additional(period, addition, unit,
				    names.getOrDefault(unit.getBuildingId(), ""), amount, at));
				List<ChargeItem> snapshots = new ArrayList<>();
				applicable.forEach(source -> snapshots.add(ChargeItem.snapshot(charge, source, at)));
				items.saveAllAndFlush(snapshots);
				existing.add(charge);
			}
		}
	}

	/** 당월 공실 상태를 동기화하고 이전 삭제의 누락 청구는 실제 삭제자 근거로만 취소합니다. */
	private void synchronizeCurrentMonthTargets(UUID propertyId, BillingPeriod period) {
		Map<UUID, Unit> allUnits = units.findByPropertyId(propertyId).stream()
		    .collect(Collectors.toMap(unit -> unit.getId(), unit -> unit));
		Map<UUID, Building> allBuildings = buildings.findByPropertyId(propertyId).stream()
		    .collect(Collectors.toMap(building -> building.getId(), building -> building));
		var at = OffsetDateTime.now(clock);
		for (var charge : charges.findByBillingPeriodId(period.getId())) {
			if (!("ISSUED".equals(charge.getStatus()) || "EXCLUDED_VACANT".equals(charge.getStatus())))
				continue;
			var unit = allUnits.get(charge.getUnitId());
			if (unit == null)
				continue;
			var building = unit.getBuildingId() == null ? null : allBuildings.get(unit.getBuildingId());
			UUID actor = unit.getDeletedAt() != null ? unit.getDeletedBy() : null;
			if (actor == null && building != null && building.getDeletedAt() != null)
				actor = building.getDeletedBy();
			// 삭제자가 없는 과거 자료에 임의의 처리자를 기록하지 않습니다. 조회에서는 삭제된 대상이 제외됩니다.
			if (actor != null) {
				requireUnallocated(charge);
				charge.cancelForUnitDeletion(actor, at);
				continue;
			}
			if (unit.getDeletedAt() == null && (building == null || building.getDeletedAt() == null)) {
				if (unit.getStatus() == UnitStatus.VACANT && "ISSUED".equals(charge.getStatus()))
					requireUnallocated(charge);
				charge.applyVacancy(unit.getStatus() == UnitStatus.VACANT, at);
			}
		}
		charges.flush();
	}

	/** 수납 정정 정책을 임의로 적용하지 않고 먼저 명시적인 수납 취소로 청구 연결을 정리하게 합니다. */
	private void requireUnallocated(Charge charge) {
		if (charges.hasActiveAllocations(List.of(charge.getId())))
			throw new BillingException(BillingException.Code.BILLING_CHARGE_HAS_PAYMENTS);
	}

}
