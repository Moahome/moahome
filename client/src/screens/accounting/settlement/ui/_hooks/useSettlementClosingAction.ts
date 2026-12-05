'use client';

import {
  useRef,
  useState
} from 'react';
import { ApiError } from '@/shared/api';
import { changeMonthlySettlement } from '../../api/monthlySettlementApi';
import type { SettlementActionRequest } from '../../api/monthlySettlementApiTypes';

/** 응답을 확인하지 못하면 본문과 요청 ID를 고정합니다. 재시도는 새 마감 건을 생성하지 않습니다. */
export function useSettlementClosingAction(propertyId: string, month: string, onSaved: () => void, onRefresh: () => void) {
  const inFlight = useRef(false);
  const retryRequest = useRef<SettlementActionRequest | null>(null);
  const [busy, setBusy] = useState(false);
  const [retrying, setRetrying] = useState(false);
  const [error, setError] = useState('');

  async function submit(entry: Omit<SettlementActionRequest, 'requestId'>) {
    if (inFlight.current)
      return;
    const request = retryRequest.current ?? {
      ...entry,
      requestId: crypto.randomUUID()
    };
    inFlight.current = true;
    setBusy(true);
    setError('');
    try {
      await changeMonthlySettlement(propertyId, month, request);
      onSaved();
    } catch (cause) {
      if (cause instanceof ApiError && cause.status >= 400 && cause.status < 500 && cause.status !== 408) {
        retryRequest.current = null;
        setRetrying(false);
        setError(cause.message);
        onRefresh();
      } else {
        retryRequest.current = request;
        setRetrying(true);
        setError('마감 처리 결과를 확인하지 못했어요. 같은 요청으로 다시 확인해주세요.');
      }
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  }

  return {
    busy,
    retrying,
    error,
    submit
  };
}
