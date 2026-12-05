import { authenticatedAPI } from '@/entities/session';
import { ApiError } from '@/shared/api';
import type {
  BalanceWorkspace,
  BankInitialBalanceInput,
  BankBillingImpact,
  CashIncomeInput,
  CashOpeningCorrectionInput,
  CashOpeningInput,
  ExternalSettlementDecisionInput,
  ExternalSettlementInput
} from './bankingBalanceApiTypes';

const INTEGER = /^-?[0-9]+$/;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const validAmount = (value: unknown): value is string => typeof value === 'string' && INTEGER.test(value);
const validNonnegative = (value: unknown): value is string => validAmount(value) && BigInt(value) >= BigInt(0);

/** 다른 관리대상의 응답과 잘못된 금액을 표시하지 않고 서버에서 확정한 보유금 결과만 사용합니다. */
export async function getBankingBalances(propertyId: string, month: string, accountId?: string, signal?: AbortSignal, startMonth = month): Promise<BalanceWorkspace> {
  const data = await authenticatedAPI<BalanceWorkspace>({
    signal,
    url: `/api/properties/${propertyId}/banking/balances`,
    data: {
      month,
      ...(startMonth !== month ? {
        startMonth
      } : {}),
      ...(accountId ? {
        accountId
      } : {})
    }
  });

  return readBankingBalances(data, propertyId, month, accountId, startMonth);
}

/** 단독 조회와 월별 정산의 일괄 조회에 같은 금액·관리대상·조회월 검증을 적용합니다. */
export function readBankingBalances(data: BalanceWorkspace, propertyId: string, month: string, accountId?: string, startMonth = month): BalanceWorkspace {
  // 사용 전 월로 이동하면 서버가 해당 월의 전체 통장 범위로 돌려줍니다. 목록에 남은 통장의 선택 불일치는 허용하지 않습니다.
  const resetToAll = accountId !== undefined && data?.accountId === null && Array.isArray(data.accounts) && !data.accounts.some((account) => account.id === accountId);
  if (data?.propertyId !== propertyId || data.month !== month || (data.startMonth ?? data.month) !== startMonth || (data.accountId !== undefined && data.accountId !== (accountId ?? null) && !resetToAll) || !Array.isArray(data.buildings) || !Array.isArray(data.entries)
    || (data.legacyOpening != null && (!/^\d{4}-\d{2}-\d{2}$/.test(data.legacyOpening.cutoffDate) || !Array.isArray(data.legacyOpening.buildings) || data.legacyOpening.buildings.some((part) => typeof part.buildingId !== 'string' || !validAmount(part.amount))))
    || !Array.isArray(data.externals) || !Array.isArray(data.incomes) || !Array.isArray(data.pending)
    || (data.bankBalance !== null && !validAmount(data.bankBalance))
    || (data.accounts !== undefined && (!Array.isArray(data.accounts) || data.accounts.some((a) => typeof a.id !== 'string' || typeof a.label !== 'string' || (a.lastUpdatedAt != null && (typeof a.lastUpdatedAt !== 'string' || !Number.isFinite(Date.parse(a.lastUpdatedAt)) || !/(Z|[+-]\d{2}:\d{2})$/.test(a.lastUpdatedAt))) || (a.calculatedBalance != null && (!validAmount(a.calculatedBalance) || !/^\d{4}-\d{2}-\d{2}$/.test(a.calculationBasisDate ?? ''))) || (a.calculationBasisDate != null && !/^\d{4}-\d{2}-\d{2}$/.test(a.calculationBasisDate)) || (a.openingDate != null && !/^\d{4}-\d{2}-\d{2}$/.test(a.openingDate)) || (a.openingBalance != null && !validNonnegative(a.openingBalance)) || (a.openingRevision !== undefined && (!Number.isSafeInteger(a.openingRevision) || a.openingRevision < 0)) || (a.balance !== null && !validAmount(a.balance)))))
    || data.buildings.some((b) => (b.accountBalances !== undefined && (!Array.isArray(b.accountBalances) || b.accountBalances.some((account) => !UUID.test(account.accountId) || (account.startBalance !== null && !validAmount(account.startBalance)) || (account.balance !== null && !validAmount(account.balance))))) || (b.openingRevision !== undefined && (!Number.isSafeInteger(b.openingRevision) || b.openingRevision < 0)) || (b.openingBalance != null && !validAmount(b.openingBalance)) || ![b.income, b.expense].every(validNonnegative) || (b.balance !== null && !validAmount(b.balance)) || (b.startBalance !== null && !validAmount(b.startBalance)) || !['READY', 'OPENING_REQUIRED'].includes(b.status))
    || data.entries.some((e) => ![e.income, e.expense].every(validNonnegative))
    || data.externals.some((e) => (e.excluded !== undefined && typeof e.excluded !== 'boolean') || (e.decisionRevision !== undefined && (!Number.isSafeInteger(e.decisionRevision) || e.decisionRevision < 0)) || ![e.amount, e.received, e.remaining].every(validNonnegative) || BigInt(e.received) + BigInt(e.remaining) !== BigInt(e.amount) || ((e.transactionId !== undefined || e.transactionAmount !== undefined) && (typeof e.transactionId !== 'string' || !UUID.test(e.transactionId) || !validNonnegative(e.transactionAmount) || BigInt(e.transactionAmount) < BigInt(e.amount))) || !Array.isArray(e.recoveries) || e.recoveries.some((r) => !validNonnegative(r.amount)))
    || data.incomes.some((i) => ![i.amount, i.available].every(validNonnegative) || !['HOUSEHOLD', 'OTHER', 'EXTERNAL'].includes(i.kind) || BigInt(i.available) > BigInt(i.amount) || (i.kind === 'EXTERNAL' && !UUID.test(i.paymentId ?? '')))
    || data.pending.some((p) => !validNonnegative(p.amount))) {
    throw new ApiError(200, 'INVALID_RESPONSE', '잔고 응답을 확인할 수 없습니다.');
  }

  return data;
}

/** 선택 통장의 초기 기준·확인한 부과·동별 보유금을 함께 정정하며 은행 직접 확인 기록과 구분합니다. */
export async function saveBankInitialBalance(propertyId: string, data: BankInitialBalanceInput) {
  await authenticatedAPI({
    url: `/api/properties/${propertyId}/banking/balances/account-openings`,
    method: 'POST',
    data
  });
}

/** 기본 통장 기준일 변경에 따른 실제 누락 청구와 저장 차단 사유를 조회합니다. */
export async function getBankBillingImpact(propertyId: string, accountId: string, cutoffDate: string, signal?: AbortSignal) {
  const result = await authenticatedAPI<BankBillingImpact>({
    url: `/api/properties/${propertyId}/banking/balances/initial-billing-impact`,
    method: 'GET',
    data: {
      accountId,
      cutoffDate
    },
    signal
  });
  if (!result || typeof result.primary !== 'boolean' || typeof result.dateChanged !== 'boolean'
    || typeof result.changed !== 'boolean' || !/^\d{4}-\d{2}$/.test(result.previousMonth)
    || !/^\d{4}-\d{2}$/.test(result.nextMonth) || typeof result.token !== 'string'
    || !Array.isArray(result.missingMonths) || result.missingMonths.some((row) => !/^\d{4}-\d{2}$/.test(row.month)
      || !Number.isSafeInteger(row.unitCount) || row.unitCount < 0 || !validAmount(row.amount))
    || !(result.blockedReason === null || typeof result.blockedReason === 'string')) {
    throw new ApiError(200, 'INVALID_RESPONSE', '부과 변경 내용을 확인할 수 없습니다.');
  }

  return result;
}

export async function saveCashOpenings(propertyId: string, data: CashOpeningInput) {
  await authenticatedAPI({
    url: `/api/properties/${propertyId}/banking/balances/openings`,
    method: 'POST',
    data
  });
}
/** 등록된 동 전체의 기준일·마감 잔고를 원자적으로 정정하고 이전 값은 서버 이력에 보존합니다. */
export async function correctCashOpenings(propertyId: string, data: CashOpeningCorrectionInput) {
  await authenticatedAPI({
    url: `/api/properties/${propertyId}/banking/balances/openings/corrections`,
    method: 'POST',
    data
  });
}
export async function assignCashIncome(propertyId: string, data: CashIncomeInput) {
  await authenticatedAPI({
    url: `/api/properties/${propertyId}/banking/balances/income-assignments`,
    method: 'POST',
    data
  });
}
export async function settleExternalExpense(propertyId: string, data: ExternalSettlementInput) {
  await authenticatedAPI({
    url: `/api/properties/${propertyId}/banking/balances/settlements`,
    method: 'POST',
    data
  });
}
/** 정산 대상 여부만 바꾸며 거래·입금·배분 금액을 삭제하지 않습니다. */
export async function decideExternalSettlement(propertyId: string, data: ExternalSettlementDecisionInput) {
  await authenticatedAPI({
    url: `/api/properties/${propertyId}/banking/balances/settlement-decisions`,
    method: 'POST',
    data
  });
}
export function balanceError(error: unknown): string {
  if (!(error instanceof ApiError))
    return '처리하지 못했어요. 입력을 유지하고 다시 시도해주세요.';
  if (error.code === 'SETTLEMENT_PERIOD_LOCKED')
    return error.message;
  const messages: Record<string, string> = {
    INVALID_BANK_CHECK_TIME: '은행에서 확인한 날짜와 시각을 현재 또는 이전으로 입력해주세요.',
    BANK_CHECK_CONFLICT: '같은 요청이 다른 내용으로 처리됐어요. 최신 확인 이력을 다시 열어주세요.',
    ACCESS_DENIED: '잔고를 조회할 권한이 없어요.',
    INITIAL_BALANCE_LOCKED: '초기 기준 정정 기간이 지나 변경할 수 없어요.',
    INITIAL_BALANCE_CONFLICT: '초기 기준이 변경됐어요. 최신 값을 확인해주세요.',
    INITIAL_BILLING_CONFIRMATION_REQUIRED: '부과 변경 내역을 다시 확인하고 동의해주세요.',
    INITIAL_BILLING_HAS_RECEIPTS: '확정 수납이 있어 부과 시작월을 변경할 수 없어요.',
    INITIAL_BILLING_HAS_APPLICATIONS: '이미 충당한 인계 선납이 있어 부과 시작월을 변경할 수 없어요.',
    INITIAL_BILLING_HAS_CHARGES: '이미 부과한 월을 제외하도록 기준일을 변경할 수 없어요.',
    INITIAL_BILLING_SETTINGS_REQUIRED: '변경할 기간의 관리비 설정이 없어 기준일을 변경할 수 없어요.',
    INITIAL_BUILDING_CONFIRMATION_REQUIRED: '새 통장 기준일의 모든 동별 보유금을 확인해주세요.',
    INITIAL_BUILDING_TOTAL_EXCEEDED: '동별 합계는 통장 시작 잔액을 넘을 수 없습니다.',
    CASH_OPENING_BANK_DATE_MISMATCH: '동별 잔고는 통장 초기 잔액 기준일과 같아야 해요. 통장 정정 화면에서 날짜를 변경해주세요.',
    INVALID_BANK_OPENING: '통장의 기초 잔액을 0원 이상의 원 단위로 입력해주세요.',
    INVALID_BANK_OPENING_DATE: '통장별 기준일은 오늘 또는 이전 날짜로 선택해주세요.',
    BANK_OPENING_CONFLICT: '통장 기초 잔액이 변경됐어요. 창을 다시 열어 최신 값을 확인해주세요.',
    PAYMENT_ACCOUNT_UNAVAILABLE: '사용 중인 통장을 선택해주세요.',
    INVALID_CASH_OPENING: '현재 관리 동 전체의 시작 잔고를 원 단위로 입력해주세요.',
    INVALID_CASH_OPENING_DATE: '기준일은 오늘 또는 이전 날짜를 선택해주세요.',
    CASH_OPENING_CONFLICT: '기준 잔고가 변경됐어요. 최신 내역을 다시 열어 확인해주세요.',
    CASH_ASSIGNMENT_CONFLICT: '이미 확정한 동과 달라요. 최신 내역을 확인해주세요.',
    EXTERNAL_SETTLEMENT_EXCLUDED: '정산에서 제외한 내역입니다. 정산 대상으로 복원한 뒤 연결해주세요.',
    EXTERNAL_SETTLEMENT_DECISION_CONFLICT: '정산 대상 상태가 변경됐어요. 최신 내역을 다시 열어주세요.',
    INVALID_EXTERNAL_SETTLEMENT: '외부 부담금과 확정된 기타 입금 거래를 확인해주세요.',
    EXTERNAL_SETTLEMENT_EXCEEDED: '연결 금액이 입금 잔여액 또는 외부 부담 잔여액보다 큽니다.',
    EXTERNAL_SETTLEMENT_CONFLICT: '이 요청은 다른 내용으로 처리됐어요. 최신 내역을 확인해주세요.'
  };

  return messages[error.code] ?? '처리하지 못했어요. 입력을 유지하고 다시 시도해주세요.';
}
