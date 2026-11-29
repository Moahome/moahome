export const VISIT_STATUS_OPTIONS = [
  {
    value: '',
    label: '전체'
  },
  {
    value: 'ACTIVE',
    label: '허용 중'
  },
  {
    value: 'SCHEDULED',
    label: '예정'
  },
  {
    value: 'EXPIRED',
    label: '만료'
  },
  {
    value: 'RELEASED',
    label: '등록 해제'
  }
] as const;
export const VISIT_SUMMARY_OPTIONS = [
  {
    value: 'ACTIVE',
    label: '허용 중',
    tone: 'success'
  },
  {
    value: 'SCHEDULED',
    label: '예정',
    tone: 'primary'
  },
  {
    value: 'EXPIRED',
    label: '만료',
    tone: 'neutral'
  },
  {
    value: 'RELEASED',
    label: '해제',
    tone: 'neutral'
  }
] as const;
