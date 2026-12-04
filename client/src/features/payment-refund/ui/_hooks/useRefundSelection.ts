import {
  useEffect,
  useState
} from 'react';
import { useRefundMatch } from './useRefundMatch';
import { useRefundCandidates } from './useRefundCandidates';
import type {
  RefundMatchInput,
  RefundSelection
} from '../../api/paymentRefundTypes';

/** 자동 일치 한 건을 최초 한 번 채우며 실패·재조회에서는 이미 발급한 요청 UUID와 선택을 보존합니다. */
export function useRefundSelection(propertyId: string, input: RefundMatchInput, value: RefundSelection | null,
  onChange: (value: RefundSelection | null) => void, disabled: boolean) {
  const [manualMode, setManualMode] = useState(false);
  const manual = manualMode || Boolean(value && !value.automatic);
  const match = useRefundMatch(propertyId, input, !manual);
  const candidates = useRefundCandidates(propertyId, input.date, manual);
  useEffect(() => {
    if (disabled || manual || value || match.data?.status !== 'MATCHED' || !match.data.candidate)
      return;
    onChange({
      paymentId: match.data.candidate.paymentId,
      requestId: crypto.randomUUID(),
      automatic: true
    });
  }, [disabled, manual, value, match.data, onChange]);

  function changeMode(next: boolean) {
    setManualMode(next);
    onChange(null);
  }

  const selected = manual ? candidates.data?.find((r) => r.paymentId === value?.paymentId) : match.data?.candidate;

  return {
    manual,
    changeMode,
    match,
    candidates,
    selected
  };
}
