'use client';

import {
  useEffect,
  useState
} from 'react';
import {
  useRouter,
  useSearchParams
} from 'next/navigation';
import type { VehicleKind } from './vehicleDetailTypes';

/** PC는 현재 목록의 상세 모달, 모바일은 조회 조건을 보존한 독립 상세 주소로 연결합니다. */
export function useVehicleNavigation(propertyId: string, kind: VehicleKind) {
  const router = useRouter();
  const params = useSearchParams();
  const [selectedId, setSelectedId] = useState('');
  const base = `/manage/${propertyId}/vehicles${kind === 'visitor' ? '/visitors' : ''}`;
  const next = new URLSearchParams();
  for (const key of ['status', 'building', 'page', 'size']) {
    const value = params.get(key);
    if (value) {
      next.set(key, value);
    }
  }
  const suffix = next.size ? `?${next}` : '';

  /** 모달을 연 채 모바일 폭으로 바뀌어도 상세를 잃지 않고 같은 항목의 페이지로 전환합니다. */
  useEffect(() => {
    if (!selectedId) {
      return;
    }
    const media = window.matchMedia('(max-width: 767px)');

    function change() {
      if (media.matches) {
        setSelectedId('');
        router.push(`${base}/${selectedId}${suffix}`);
      }
    }

    media.addEventListener('change', change);

    return () => media.removeEventListener('change', change);
  }, [selectedId, base, suffix, router]);

  function open(id?: string) {
    if (!id) {
      router.push(`${base}/new${suffix}`);

      return;
    }
    if (window.matchMedia('(max-width: 767px)').matches) {
      router.push(`${base}/${id}${suffix}`);

      return;
    }
    setSelectedId(id);
  }

  function close() {
    setSelectedId('');
  }

  function edit(id: string) {
    setSelectedId('');
    router.push(`${base}/${id}/edit${suffix}`);
  }

  function leave() {
    router.replace(`${base}${suffix}`);
  }

  return {
    open,
    close,
    edit,
    leave,
    selectedId
  };
}
