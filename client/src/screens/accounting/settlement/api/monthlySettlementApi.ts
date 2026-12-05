import { authenticatedAPI } from '@/entities/session';
import { ApiError } from '@/shared/api';
import {
  readBankingBalances,
  readBankingWorkspace
} from '@/widgets/banking-workspace';
import { readPaymentLedger } from '@/widgets/payment-workspace';
import type {
  MonthlySettlementSnapshot,
  SettlementAction,
  SettlementActionRequest,
  SettlementActionResult
} from './monthlySettlementApiTypes';

const MONTH = /^[1-9][0-9]{3}-(0[1-9]|1[0-2])$/;

function isAction(value: unknown): value is SettlementAction {
  return value === 'CLOSE' || value === 'REOPEN';
}

/** 서버의 동일 스냅샷을 기존 업무별 검증기로 확인하며 일부 실패를 빈 자료나 0원으로 바꾸지 않습니다. */
export async function getMonthlySettlement(propertyId: string, month?: string, signal?: AbortSignal, reportRevision?: number): Promise<MonthlySettlementSnapshot> {
  const data = await authenticatedAPI<MonthlySettlementSnapshot>({
    signal,
    url: `/api/properties/${propertyId}/closing/monthly`,
    data: {
      ...(month ? {
        month
      } : {}),
      ...(reportRevision ? {
        reportRevision
      } : {})
    }
  });
  if (data?.propertyId !== propertyId || !MONTH.test(data.month)
    || (month !== undefined && data.month !== month) || typeof data.generatedAt !== 'string'
    || !Number.isFinite(Date.parse(data.generatedAt))) {
    throw new ApiError(200, 'INVALID_RESPONSE', '월별 정산 자료를 확인할 수 없습니다.');
  }
  readBankingWorkspace(data.banking, propertyId);
  readBankingBalances(data.balances, propertyId, data.month);
  readPaymentLedger(data.payments, propertyId);
  const closing = data.closing;
  if ((reportRevision !== undefined && closing?.reportRevision !== reportRevision) || (closing !== undefined
    && (!closing || !Number.isSafeInteger(closing.revision) || closing.revision < 0
      || [closing.closed, closing.locked, closing.canManage, closing.canClose, closing.canReopen].some((value) => typeof value !== 'boolean')
      || (closing.latestClosedMonth !== null && !MONTH.test(closing.latestClosedMonth))
      || (closing.reportRevision !== null && (!Number.isSafeInteger(closing.reportRevision) || closing.reportRevision < 1))
      || !Array.isArray(closing.checks) || closing.checks.some((check) => !check || !['classification', 'accounts', 'buildings'].includes(check.code)
        || !Number.isSafeInteger(check.count) || check.count < 0 || typeof check.blocking !== 'boolean')
      || !Array.isArray(closing.history) || closing.history.some((event) => !event || !isAction(event.action)
        || !Number.isSafeInteger(event.revision) || event.revision < 1 || typeof event.actorName !== 'string'
        || typeof event.actedAt !== 'string' || !Number.isFinite(Date.parse(event.actedAt))
        || (event.reason !== null && typeof event.reason !== 'string'))))) {
    throw new ApiError(200, 'INVALID_RESPONSE', '월 마감 상태를 확인할 수 없습니다.');
  }

  return data;
}

/** 같은 요청 ID·월·상태 번호로 재시도하며 저장한 상태 변경 번호를 확인합니다. */
export async function changeMonthlySettlement(propertyId: string, month: string, request: SettlementActionRequest) {
  const result = await authenticatedAPI<SettlementActionResult>({
    url: `/api/properties/${propertyId}/closing/monthly/${month}/actions`,
    method: 'POST',
    data: request,
    timeoutMs: 60_000
  });
  if (result?.action !== request.action || result.revision !== request.revision + 1)
    throw new ApiError(200, 'INVALID_RESPONSE', '마감 처리 결과를 확인하지 못했습니다. 같은 요청으로 다시 시도해주세요.');

  return result;
}
