import { authenticatedAPI } from '@/entities/session';
import {
  ApiError,
  reportApiError
} from '@/shared/api';
import type {
  BankTransferInput,
  BankTransferFromTransactionInput,
  BankTransferAllocationsInput
} from './bankingApiTypes';

import type { ExpenseDraft } from '@/entities/banking';
import type {
  BankingPreview,
  BankingExpenseInput,
  BankingSelection,
  BankingTransaction,
  BankingWorkspaceData
} from './bankingApiTypes';
import type { ManualExpenseInput } from './bankingApiTypes';

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const AMOUNT = /^[0-9]{1,15}$/;

/** 서버가 확정한 범위·방향·원 단위 금액을 확인한 뒤 화면에 반영합니다. */
function validRows(rows: BankingTransaction[]): boolean {
  return Array.isArray(rows) && rows.length <= 100_000 && rows.every((row) => row && UUID.test(row.id) && UUID.test(row.accountId)
    && (row.sourceType === undefined || ['BANK_IMPORT', 'MANUAL', 'TRANSFER_AUTO', 'TRANSFER_MANUAL'].includes(row.sourceType))
    && (row.transferId == null || UUID.test(row.transferId))
    && (row.transferAccountId == null || UUID.test(row.transferAccountId))
    && (row.transferAllocations === undefined || (Array.isArray(row.transferAllocations) && row.transferAllocations.every((part) => UUID.test(part.buildingId) && AMOUNT.test(part.amount) && BigInt(part.amount) > BigInt(0))
      && (!row.transferAllocations.length || row.transferAllocations.reduce((sum, part) => sum + BigInt(part.amount), BigInt(0)) === BigInt(row.amount))))
    && (row.automaticTransfer === undefined || typeof row.automaticTransfer === 'boolean')
    && (row.sourceType !== 'TRANSFER_AUTO' || (row.automaticTransfer === true && Boolean(row.transferId)
      && Boolean(row.transferAccountId) && row.transferCandidate === true && ['TRANSFER', 'CANCELED'].includes(row.status)
      && row.balance === null && row.paymentId === null && row.expense === null && row.incomeAllocation == null))
    && (row.sourceType !== 'TRANSFER_MANUAL' || (row.automaticTransfer === true && Boolean(row.transferId) && Boolean(row.transferAccountId)
      && row.transferCandidate === true && ['TRANSFER', 'CANCELED'].includes(row.status) && row.balance === null && row.paymentId === null && row.expense === null))
    && (row.sourceType !== 'MANUAL' || (row.direction === 'EXPENSE' && row.status === 'CONFIRMED'
      && row.expense?.id === row.id && row.balance === null && row.paymentId === null))
    && /^\d{4}-\d{2}-\d{2}$/.test(row.date) && typeof row.payer === 'string' && typeof row.amount === 'string'
    && AMOUNT.test(row.amount) && BigInt(row.amount) > BigInt(0) && ['INCOME', 'EXPENSE'].includes(row.direction)
    && (row.balance === null || (typeof row.balance === 'string' && /^-?[0-9]{1,15}$/.test(row.balance)))
    && (row.paymentId === null || UUID.test(row.paymentId)) && typeof row.unitId === 'string'
    && ['PENDING', 'ON_HOLD', 'CONFIRMED', 'CANCELED', 'LINKED', 'TRANSFER_PENDING', 'TRANSFER'].includes(row.status)
    && (row.receiptType == null || ['HOUSEHOLD', 'OTHER'].includes(row.receiptType))
    && (row.incomeAllocation == null || (row.direction === 'INCOME' && row.receiptType === 'OTHER'
      && UUID.test(row.incomeAllocation.id) && typeof row.incomeAllocation.category === 'string'
      && ['EQUAL', 'RATIO', 'AMOUNT'].includes(row.incomeAllocation.mode) && Array.isArray(row.incomeAllocation.allocations)
      && row.incomeAllocation.allocations.length > 0 && row.incomeAllocation.allocations.every((a) => (a.buildingId === null || UUID.test(a.buildingId)) && typeof a.label === 'string' && AMOUNT.test(a.amount) && BigInt(a.amount) > BigInt(0))
      && row.incomeAllocation.allocations.reduce((sum, a) => sum + BigInt(a.amount), BigInt(0)) === BigInt(row.amount)))
    && (row.expense === null || (UUID.test(row.expense.id) && typeof row.expense.category === 'string'
      && (row.expense.refundUnitLabel == null || (Boolean(row.expense.refundPaymentId) && typeof row.expense.refundUnitLabel === 'string'))
      && (row.expense.refundPayer == null || (Boolean(row.expense.refundPaymentId) && typeof row.expense.refundPayer === 'string'))
      && (row.expense.accountCode == null || (typeof row.expense.accountCode === 'string' && (/^8\d{2}$/.test(row.expense.accountCode) || (row.expense.accountCode === '102' && UUID.test(row.expense.refundPaymentId ?? '')))))
      && (row.expense.accountName == null || (typeof row.expense.accountName === 'string' && Boolean(row.expense.accountName.trim())))
      && ['EQUAL', 'RATIO', 'AMOUNT', 'PROPERTY'].includes(row.expense.mode) && Array.isArray(row.expense.allocations)
      && row.expense.allocations.every((a) => (a.buildingId === null || UUID.test(a.buildingId)) && typeof a.label === 'string' && AMOUNT.test(a.amount)))));
}

export function readWorkspace(result: BankingWorkspaceData, propertyId: string): BankingWorkspaceData {
  if (result?.expenseAccounts !== undefined && (!Array.isArray(result.expenseAccounts)
    || result.expenseAccounts.some((account) => !account || typeof account.code !== 'string' || !/^8\d{2}$/.test(account.code)
      || typeof account.name !== 'string' || !account.name.trim())
    || new Set(result.expenseAccounts.map((account) => account.code)).size !== result.expenseAccounts.length)) {
    throw new ApiError(200, 'INVALID_RESPONSE', '비용 과목 목록을 확인할 수 없습니다.');
  }
  if (result?.accounts && (!Array.isArray(result.accounts) || !result.accounts.every((a) => UUID.test(a.id) && typeof a.bankName === 'string'
    && typeof a.last4 === 'string' && typeof a.isPrimary === 'boolean' && ['ACTIVE', 'CLOSED', 'INACTIVE'].includes(a.status)
    && (a.alias === null || typeof a.alias === 'string')
    && (a.availableFrom == null || /^\d{4}-\d{2}-\d{2}$/.test(a.availableFrom))
    && (a.closedOn == null || /^\d{4}-\d{2}-\d{2}$/.test(a.closedOn))
    && (a.hasHistory === undefined || typeof a.hasHistory === 'boolean')
    && (a.bankCode === undefined || typeof a.bankCode === 'string')
    && (a.importSupport === undefined || (a.importSupport !== null
      && typeof a.bankCode === 'string' && typeof a.importSupport.enabled === 'boolean'
      && typeof a.importSupport.message === 'string' && Array.isArray(a.importSupport.extensions)
      && a.importSupport.extensions.every((extension) => ['.xls', '.xlsx', '.csv'].includes(extension))
      && (a.importSupport.enabled ? a.importSupport.extensions.length > 0 : a.importSupport.extensions.length === 0))))))
    throw new ApiError(200, 'INVALID_RESPONSE', '통장 목록을 확인할 수 없습니다.');
  if (!result || result.propertyId !== propertyId || !validRows(result.rows) || !Array.isArray(result.buildings)
    || !result.buildings.every((b) => UUID.test(b.id) && typeof b.label === 'string') || !Array.isArray(result.units)
    || !result.units.every((u) => UUID.test(u.id) && typeof u.label === 'string'
      && (u.residentNames === undefined || (Array.isArray(u.residentNames) && u.residentNames.every((name) => typeof name === 'string')))) || !Array.isArray(result.rules)) {
    throw new ApiError(200, 'INVALID_RESPONSE', '통장 응답을 확인할 수 없습니다.');
  }
  if (result.expenseRevisions !== undefined && (!result.expenseRevisions || typeof result.expenseRevisions !== 'object'
    || Array.isArray(result.expenseRevisions) || Object.entries(result.expenseRevisions).some(([id, revision]) =>
    !UUID.test(id) || !Number.isSafeInteger(revision) || revision < 1)))
    throw new ApiError(200, 'INVALID_RESPONSE', '지출 취소 이력을 확인할 수 없습니다.');
  if (result.deletionGroups !== undefined && (!Array.isArray(result.deletionGroups)
    || result.deletionGroups.some((group) => !group || !UUID.test(group.id)
      || typeof group.requiresCancellation !== 'boolean' || !Array.isArray(group.transactionIds)
      || group.transactionIds.length !== 2 || new Set(group.transactionIds).size !== 2
      || group.transactionIds.some((id) => !UUID.test(id) || !result.rows.some((row) => row.id === id))))) {
    throw new ApiError(200, 'INVALID_RESPONSE', '이체 연결 정보를 확인할 수 없습니다.');
  }

  return result;
}
export async function getBankingWorkspace(propertyId: string, signal?: AbortSignal) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    signal,
    url: `/api/properties/${propertyId}/banking/workspace`
  }), propertyId);
}
export async function previewBankingFile(propertyId: string, file: File, accountId?: string) {
  const data = new FormData();
  data.append('file', file);
  if (accountId)
    data.append('accountId', accountId);
  const result = await authenticatedAPI<BankingPreview>({
    url: `/api/properties/${propertyId}/banking/import/preview`,
    method: 'POST',
    data,
    timeoutMs: 60_000
  });
  if (!result || result.propertyId !== propertyId || !validRows(result.rows) || result.rows.length > 5000
    || (result.alreadyCountedIds !== undefined && (!Array.isArray(result.alreadyCountedIds)
      || result.alreadyCountedIds.some((id) => typeof id !== 'string' || !UUID.test(id))))
    || (result.period != null && (!/^\d{4}-\d{2}-\d{2}$/.test(result.period.from)
      || !/^\d{4}-\d{2}-\d{2}$/.test(result.period.to) || result.period.from > result.period.to))
    || !Number.isInteger(result.duplicateCount) || result.duplicateCount < 0 || !Number.isInteger(result.beforeCutoffCount) || result.beforeCutoffCount < 0) {
    throw new ApiError(200, 'INVALID_RESPONSE', '미리보기 응답을 확인할 수 없습니다.');
  }

  const ids = new Set(result.rows.map((row) => row.id));
  if (result.alreadyCountedIds?.some((id) => !ids.has(id)))
    throw new ApiError(200, 'INVALID_RESPONSE', '미리보기 거래를 확인할 수 없습니다.');

  return result;
}
/** 선택 ID와 분류만 전송하고 원본 일시·금액은 서버가 파일을 다시 읽어 검증합니다. */
export async function importBankingFile(propertyId: string, file: File, rows: BankingSelection[], accountId?: string) {
  const data = new FormData();
  data.append('file', file);
  data.append('selection', new Blob([JSON.stringify({
    rows,
    accountId
  })], {
    type: 'application/json'
  }));

  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/import`,
    method: 'POST',
    data,
    timeoutMs: 60_000
  }), propertyId);
}
export async function confirmBankingExpense(propertyId: string, id: string, data: BankingExpenseInput) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/transactions/${id}/expense`,
    method: 'POST',
    data
  }), propertyId);
}

/** 편집 시작 시의 확정 ID·과목을 함께 보내 중간에 변경된 지출을 덮어쓰지 않습니다. */
export async function editBankingExpense(propertyId: string, expenseId: string, previousAccountCode: string | null, draft: ExpenseDraft) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/expenses/${expenseId}/edit`,
    method: 'POST',
    data: {
      previousAccountCode,
      expense: {
        category: draft.category,
        note: draft.note,
        accountCode: draft.accountCode || null,
        mode: draft.mode,
        saveAsRule: draft.saveAsRule,
        allocations: draft.allocations
      }
    }
  }), propertyId);
}

/** 취소한 뒤 같은 출금이 재분류되더라도 처음 선택한 확정 지출에만 요청합니다. */
export async function cancelBankingExpense(propertyId: string, expenseId: string) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/expenses/${expenseId}/cancel`,
    method: 'POST'
  }), propertyId);
}

/** 은행 원본 ID와 기존 지출 ID가 재시도 식별자이며 연결된 지출 본문은 다시 저장하지 않습니다. */
export async function linkManualBankingExpense(propertyId: string, transactionId: string, expenseId: string) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/transactions/${transactionId}/manual-expense`,
    method: 'POST',
    data: {
      expenseId
    }
  }), propertyId);
}

/** 요청 UUID는 재시도에도 유지하며 확정된 지출과 최신 목록을 함께 검증합니다. */
export async function createManualExpense(propertyId: string, data: ManualExpenseInput) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/expenses/manual`,
    method: 'POST',
    data
  }), propertyId);
}
/** 선택한 은행 원본·미연결 수동 입금을 함께 삭제하고 서버가 재계산한 목록을 반환합니다. */
export async function deleteBankingTransactions(propertyId: string, transactionIds: string[], paymentIds: string[] = [], manualExpenseIds: string[] = []) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/transactions/delete`,
    method: 'POST',
    data: {
      transactionIds,
      ...(paymentIds.length ? {
        paymentIds
      } : {}),
      ...(manualExpenseIds.length ? {
        manualExpenseIds
      } : {})
    }
  }), propertyId);
}
/** 기타 입금의 전액 배분을 원본 한 건에 연결하며 같은 요청 재시도는 중복 저장하지 않습니다. */
export async function allocateBankingIncome(propertyId: string, id: string, data: ExpenseDraft) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/transactions/${id}/income-allocation`,
    method: 'POST',
    data
  }), propertyId);
}
/** 같은 금액의 반대 방향 원본을 명시적으로 선택하고 서버가 같은 대상·다른 통장을 다시 검증합니다. */
export async function connectBankTransfer(propertyId: string, data: BankTransferInput) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/transfers`,
    method: 'POST',
    data
  }), propertyId);
}
/** 한쪽 은행 원본과 상대 통장을 지정하며 원본에 없는 입출금을 수동 생성하지 않습니다. */
export async function postBankTransfer(propertyId: string, data: BankTransferFromTransactionInput) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/transfers/from-transaction`,
    method: 'POST',
    data
  }), propertyId);
}
/** 기존 이체에도 동별 전액 이동을 한 번 확정하고 양쪽 잔액을 같은 원본에서 다시 조회합니다. */
export async function allocateBankTransfer(propertyId: string, id: string, data: BankTransferAllocationsInput) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/transfers/${id}/allocations`,
    method: 'POST',
    data
  }), propertyId);
}
export async function cancelBankTransfer(propertyId: string, id: string) {
  return readWorkspace(await authenticatedAPI<BankingWorkspaceData>({
    url: `/api/properties/${propertyId}/banking/transfers/${id}/cancel`,
    method: 'POST'
  }), propertyId);
}
export function bankingError(error: unknown): string {
  // HTTP 성공 이후의 응답 검증 오류와 화면 처리 예외도 개발 콘솔에서 원인을 추적합니다.
  reportApiError(error, {
    source: '통장 관리'
  });
  if (!(error instanceof ApiError))
    return '통장 정보를 처리하지 못했어요. 다시 시도해주세요.';
  if (error.code === 'SETTLEMENT_PERIOD_LOCKED')
    return error.message;
  const messages: Record<string, string> = {
    EXPENSE_CANCEL_NOT_ALLOWED: '은행 출금에서 직접 확정한 일반 지출만 수정하거나 취소할 수 있어요.',
    EXPENSE_RECOVERY_LINKED: '외부부담금을 이미 회수한 지출은 수정할 수 없어요. 잔고·정산에서 회수 내역을 확인해주세요.',
    EXPENSE_SETTLEMENT_EXCLUDED: '정산에서 제외한 외부부담금이 있어요. 잔고·정산에서 먼저 복원해주세요.',
    EXPENSE_NOT_FOUND: '지출 내역이 변경됐어요. 거래를 다시 열어 확인해주세요.',
    BANK_TRANSACTION_NOT_FOUND: '출금 원본을 찾을 수 없어요. 거래 목록을 다시 확인해주세요.',
    EXPENSE_PAYABLE_LINKED: '미지급금에서 지급 연결을 먼저 해제해주세요.',
    EXPENSE_REVISION_CONFLICT: '지출 확정 상태가 변경됐어요. 거래를 다시 열어 확인해주세요.',
    EXPENSE_BANK_LINK_CONFLICT: '연결할 거래가 변경됐거나 이미 처리됐어요. 같은 통장·거래일·금액의 미확정 출금과 수동 지출을 다시 확인해주세요.',
    EXPENSE_DUPLICATE_REVIEW_REQUIRED: '같은 조건의 수동 지출이 있어요. 기존 지출에 연결하거나 서로 다른 지출인지 확인해주세요.',
    INVALID_ACCOUNTING_ACCOUNT: '선택한 비용 과목을 확인해주세요.',
    INVALID_MANUAL_EXPENSE: '지출명과 0원보다 큰 출금액을 입력해주세요.',
    INVALID_MANUAL_EXPENSE_DATE: '오늘 또는 이전 출금일을 선택해주세요.',
    INVALID_TRANSFER_ALLOCATION: '이체할 동과 금액을 확인해주세요.',
    BANK_TRANSFER_BALANCE_REQUIRED: '출금 통장의 동별 기준 잔고를 먼저 확인해주세요.',
    BANK_TRANSFER_BALANCE_EXCEEDED: '동별 이체금액이 출금 통장의 보유금을 초과합니다. 최신 보유금을 확인해주세요.',
    BANK_TRANSFER_ALLOCATION_MISMATCH: '동별 이체금액 합계를 전체 이체금액과 맞춰주세요.',
    BANK_TRANSFER_ALLOCATION_CONFLICT: '이미 저장한 동별 이동금액과 다릅니다. 최신 이체 내역을 확인해주세요.',
    INVALID_TRANSFER_ACCOUNT: '이체한 상대 관리 통장을 선택해주세요.',
    BANK_TRANSFER_MATCH_AMBIGUOUS: '날짜·금액이 같은 이체가 여러 건입니다. 거래를 확인한 뒤 다시 시도해주세요.',
    BANK_TRANSFER_CONFIRM_REQUIRED: '이미 상대 통장에 반영된 이체입니다. 관리 통장 간 이체로 확인해주세요.',
    BANK_TRANSFER_CANCEL_REQUIRED: '이체 상세에서 양쪽 장부 반영을 먼저 취소해주세요.',
    BANK_TRANSFER_ACCOUNT_CONFLICT: '계좌 이체 설정을 확인해주세요.',
    BANK_TRANSFER_CONFLICT: '다른 통장의 같은 금액 입출금인지 확인해주세요. 이미 처리된 연결은 다시 열어주세요.',
    BANK_TRANSFER_DELETE_PAIR_REQUIRED: '연결된 이체는 연결을 해제한 뒤 삭제하거나 양쪽 거래를 함께 선택해주세요.',
    PAYMENT_DELETE_NOT_ALLOWED: '은행에 연결된 수납은 해당 은행 거래를 선택해 삭제해주세요.',
    OTHER_INCOME_REQUIRED: '이자 등 기타 입금으로 확정한 뒤 동별로 배분해주세요.',
    INCOME_ALREADY_SETTLED: '외부 정산에 연결한 입금은 동별로 중복 배분할 수 없어요.',
    OPENING_BALANCE_REQUIRED: '기존 잔액 인계에서 관리 시작을 먼저 확정해주세요.',
    ACCESS_DENIED: '이 관리대상의 통장 관리 권한이 없어요.',
    PAYMENT_ACCOUNT_UNAVAILABLE: '등록된 공용 기본 관리계좌를 확인해주세요.',
    BANK_IMPORT_UNSUPPORTED: '선택한 은행의 거래내역 업로드는 아직 지원하지 않습니다.',
    BANK_DUPLICATE_REVIEW_REQUIRED: '기존 거래와 중복 여부를 확인할 수 없어요. 기존 원본과 파일의 거래일시·잔액·내용을 확인해주세요.',
    INVALID_BANK_FILE: '선택한 은행의 지원 파일 형식을 확인해주세요. 최대 5MB이며 수식은 지원하지 않아요.',
    INVALID_BANK_HEADER: '선택한 통장의 은행과 파일 양식이 일치하는지 확인해주세요.',
    INVALID_BANK_ROW: '거래의 날짜·내용·입출금 금액을 확인해주세요.',
    EMPTY_BANK_FILE: '가져올 입출금 거래가 없어요.',
    BANK_ROW_LIMIT: '거래내역은 최대 5,000행까지 지원해요.',
    PAYMENT_REFUND_EXCEEDS_AVAILABLE: '출금액이 이 입금의 반환 가능액을 초과했어요. 원입금과 환급 내역을 확인해주세요.',
    PAYMENT_REFUND_MATCH_CHANGED: '이름·금액이 일치하는 입금이 변경됐어요. 자동 매칭 결과를 다시 확인해주세요.',
    PAYMENT_REFUND_CONFLICT: '이미 분류한 출금이거나 반환할 수 없는 입금이에요. 최신 내역을 확인해주세요.',
    PAYMENT_REQUEST_CONFLICT: '이미 처리한 요청과 내용이 달라요. 최신 내역을 확인해주세요.',
    INVALID_BANK_SELECTION: '선택과 파일이 일치하지 않아요. 미리보기를 다시 확인해주세요.',
    INVALID_EXPENSE_TARGET: '부담 동이 변경됐어요. 현재 관리대상의 동을 다시 선택해주세요.',
    INVALID_EXPENSE_ALLOCATION: '지출명·부담할 곳·금액을 확인해주세요.',
    EXPENSE_ALLOCATION_MISMATCH: '부담액 합계가 출금액과 일치해야 해요. 비율 합계는 100%로 맞춰주세요.',
    ALLOCATION_REMAINDER_REQUIRED: '원 미만 금액이 남아요. 금액 직접 입력으로 조정해주세요.',
    BANK_REQUEST_CONFLICT: '이미 확정한 지출과 내용이 달라요. 최신 거래를 확인해주세요.',
    PAYMENT_DUPLICATE_REVIEW_REQUIRED: '같은 수동 수납이 있어요. 세대 지정을 해제하고 가져온 뒤 상세에서 기존 수납 연결을 확인해주세요.',
    PAYMENT_UNIT_UNAVAILABLE: '현재 사용 중인 세대를 다시 선택해주세요.',
    NETWORK_ERROR: '서버에 연결하지 못했어요. 선택과 입력을 유지하고 다시 시도해주세요.',
  };

  return messages[error.code] ?? '통장 정보를 처리하지 못했어요. 입력을 확인하고 다시 시도해주세요.';
}
