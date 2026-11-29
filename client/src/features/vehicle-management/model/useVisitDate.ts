'use client';

import {
  useEffect,
  useState
} from 'react';
import { getVisitToday } from './visitPeriod';

/** 서버 조회 시각에 경과 시간을 더해 자정·탭 복귀 시 상태를 갱신하며 입력 초안은 건드리지 않습니다. */
export function useVisitDate(generatedAt?: string, receivedAt?: number) {
  const [today, setToday] = useState(() => getVisitToday());
  useEffect(() => {
    const epoch = generatedAt ? Date.parse(generatedAt) + Math.max(0, Date.now() - (receivedAt ?? Date.now())) : Date.now();
    const anchor = performance.now();
    const wallAnchor = Date.now();
    let timer: ReturnType<typeof setTimeout>;

    function update() {
      clearTimeout(timer);
      const now = epoch + Math.max(0, performance.now() - anchor, Date.now() - wallAnchor);
      const date = getVisitToday(now);
      setToday(date);
      const next = Date.parse(`${date}T00:00:00+09:00`) + 86400000;
      timer = setTimeout(update, Math.max(50, next - now + 25));
    }

    function resume() {
      if (document.visibilityState === 'visible') {
        update();
      }
    }

    update();
    document.addEventListener('visibilitychange', resume);
    window.addEventListener('focus', update);

    return () => {
      clearTimeout(timer);
      document.removeEventListener('visibilitychange', resume);
      window.removeEventListener('focus', update);
    };
  }, [generatedAt, receivedAt]);

  return today;
}
