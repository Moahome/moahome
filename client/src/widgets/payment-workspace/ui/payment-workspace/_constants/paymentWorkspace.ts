export const PAYMENT_STATUS_TONES = {
  PENDING: 'warning',
  ON_HOLD: 'warning',
  CONFIRMED: 'success',
  CANCELED: 'neutral',
  LINKED: 'success',
  OPENING: 'neutral'
} as const;
export const IMPORT_PAGE_SIZE = 10;

export const PAYMENT_TABS = [
  {
    id: 'PENDING',
    label: '확인 필요'
  },
  {
    id: 'ON_HOLD',
    label: '보류'
  },
  {
    id: 'CONFIRMED',
    label: '처리 완료'
  },
  {
    id: 'OTHER',
    label: '기타 입금'
  },
  {
    id: 'CANCELED',
    label: '취소 이력'
  }
] as const;

export const PAYMENT_PAGE_SIZES = [10, 20, 50] as const;
export const PAYMENT_PAGE_SIZE_OPTIONS = PAYMENT_PAGE_SIZES.map((size) => ({
  value: String(size),
  label: `${size}개씩 보기`
}));
