import { authenticatedAPI } from '@/entities/session';
import { ApiError } from '@/shared/api';
import type {
  RefundCandidate,
  RefundMatch,
  RefundMatchInput,
  RefundReceiptLedger,
  RefundSelection,
  SavedRefund
} from './paymentRefundTypes';

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const AMOUNT = /^[0-9]{1,15}$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;

/** 구버전 통장 응답에 대상명이 없으면 같은 관리대상의 수납 원장에서 연결된 원입금을 찾습니다. */
export async function getRefundReceiptOwner(propertyId: string, paymentId: string, signal?: AbortSignal) {
  const ledger = await authenticatedAPI<RefundReceiptLedger>({
    url: `/api/properties/${propertyId}/payments/workspace`,
    signal
  });
  if (ledger?.propertyId !== propertyId || !Array.isArray(ledger.payments) || !Array.isArray(ledger.units))
    throw new ApiError(200, 'INVALID_RESPONSE', '환급 대상 정보를 불러올 수 없습니다.');
  const payment = ledger.payments.find((item) => item?.id === paymentId);
  if (!payment || payment.status !== 'CONFIRMED' || payment.receiptType === 'OTHER'
    || !UUID.test(payment.unitId) || typeof payment.payer !== 'string')
    return null;
  const unit = ledger.units.find((item) => item?.id === payment.unitId);

  return {
    unitLabel: typeof unit?.label === 'string' ? unit.label : '',
    payer: payment.payer
  };
}

/** 후보는 서버의 현재 반환 가능액만 사용하며 금액은 원 단위 문자열로 검증합니다. */
export async function getRefundCandidates(propertyId: string, date: string, signal?: AbortSignal) {
  const result = await authenticatedAPI<RefundCandidate[]>({
    url: `/api/properties/${propertyId}/payments/refunds/candidates?date=${date}`,
    signal
  });
  if (!Array.isArray(result) || !result.every((r) => r && UUID.test(r.paymentId) && UUID.test(r.unitId)
    && typeof r.label === 'string' && typeof r.payer === 'string' && DATE.test(r.date)
    && typeof r.amount === 'string' && typeof r.available === 'string' && typeof r.refunded === 'string'
    && AMOUNT.test(r.amount) && AMOUNT.test(r.available) && AMOUNT.test(r.refunded)
    && BigInt(r.available) > BigInt(0) && BigInt(r.available) <= BigInt(r.amount)))
    throw new ApiError(200, 'INVALID_RESPONSE', '환급할 입금을 확인할 수 없습니다.');

  return result;
}

/** 이름·금액은 URL에 노출하지 않으며 미리보기 제안은 실제 은행 출금을 변경하지 않습니다. */
export async function getRefundMatch(propertyId: string, input: RefundMatchInput, signal?: AbortSignal) {
  const result = await authenticatedAPI<RefundMatch>({
    url: `/api/properties/${propertyId}/payments/refunds/match`,
    method: 'POST',
    data: input,
    signal
  });
  if (!result || result.propertyId !== propertyId || !['MATCHED', 'NO_MATCH', 'AMOUNT_MISMATCH', 'AMBIGUOUS'].includes(result.status))
    throw new ApiError(200, 'INVALID_RESPONSE', '자동 매칭 결과를 확인할 수 없습니다.');
  const candidate = result.candidate;
  if (result.status !== 'MATCHED') {
    if (candidate !== null)
      throw new ApiError(200, 'INVALID_RESPONSE', '자동 매칭 결과를 확인할 수 없습니다.');

    return result;
  }
  if (!candidate || !UUID.test(candidate.paymentId) || !UUID.test(candidate.unitId)
    || typeof candidate.label !== 'string' || typeof candidate.payer !== 'string' || !DATE.test(candidate.date)
    || candidate.date > input.date || typeof candidate.amount !== 'string' || !AMOUNT.test(candidate.amount)
    || typeof candidate.available !== 'string' || !AMOUNT.test(candidate.available)
    || typeof candidate.refunded !== 'string' || !AMOUNT.test(candidate.refunded)
    || BigInt(candidate.available) !== BigInt(input.amount) || BigInt(candidate.amount) < BigInt(candidate.available)
    || BigInt(candidate.available) <= BigInt(0))
    throw new ApiError(200, 'INVALID_RESPONSE', '자동 매칭 결과를 확인할 수 없습니다.');

  return result;
}

/** 같은 선택의 재시도는 동일 UUID와 본문으로 보내 중복 환급을 방지합니다. */
export async function confirmPaymentRefund(propertyId: string, transactionId: string, selection: RefundSelection) {
  const result = await authenticatedAPI<SavedRefund>({
    url: `/api/properties/${propertyId}/payments/refunds${selection.automatic ? '/automatic' : ''}`,
    method: 'POST',
    data: {
      id: selection.requestId,
      paymentId: selection.paymentId,
      transactionId
    }
  });
  if (!result || result.id !== selection.requestId || result.paymentId !== selection.paymentId
    || result.bankTransactionId !== transactionId || !['ACTIVE', 'CANCELED'].includes(result.status))
    throw new ApiError(200, 'INVALID_RESPONSE', '환급 결과를 확인할 수 없습니다. 같은 요청으로 다시 확인해주세요.');

  return result;
}

export async function cancelPaymentRefund(propertyId: string, id: string) {
  const result = await authenticatedAPI<SavedRefund>({
    url: `/api/properties/${propertyId}/payments/refunds/${id}/cancel`,
    method: 'POST'
  });
  if (!result || result.id !== id || result.status !== 'CANCELED')
    throw new ApiError(200, 'INVALID_RESPONSE', '환급 취소 결과를 확인할 수 없습니다.');

  return result;
}

export function refundError(error: unknown) {
  if (!(error instanceof ApiError))
    return '환급을 처리하지 못했어요. 선택을 유지하고 다시 시도해주세요.';
  const messages: Record<string, string> = {
    PAYMENT_REFUND_EXCEEDS_AVAILABLE: '출금액이 이 입금의 반환 가능액을 초과했어요. 원입금과 환급 내역을 확인해주세요.',
    PAYMENT_REFUND_MATCH_CHANGED: '이름·금액이 일치하는 입금이 변경됐어요. 자동 매칭 결과를 다시 확인해주세요.',
    PAYMENT_REFUND_CONFLICT: '이미 분류한 출금이거나 반환할 수 없는 입금이에요. 최신 내역을 확인해주세요.',
    PAYMENT_REQUEST_CONFLICT: '같은 요청의 내용이 달라요. 최신 내역을 확인해주세요.',
    PAYMENT_CONFLICT: '입금이나 출금 상태가 변경됐어요. 최신 내역을 확인해주세요.',
    ACCESS_DENIED: '이 관리대상의 환급 처리 권한이 없어요.'
  };

  return messages[error.code] ?? error.message;
}
