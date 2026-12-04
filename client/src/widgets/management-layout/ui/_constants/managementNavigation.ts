import type { ServiceIconName } from '@/shared/ui/service-icon';

export interface ManagementMenuLink {
  id: string;
  label: string;
  path: string;
  available: boolean;
  statusLabel?: string;
}

type ManagementMenuItem = {
  id: string;
  label: string;
  icon: ServiceIconName;
} & ({ children: ManagementMenuLink[] } | { path: string;
available: boolean });

export const MANAGEMENT_NAVIGATION: ManagementMenuItem[] = [
  {
    id: 'dashboard',
    label: '대시보드',
    icon: 'home',
    path: 'dashboard',
    available: true
  },
  {
    id: 'households',
    label: '세대 관리',
    icon: 'users',
    children: [
      {
        id: 'household-list',
        label: '세대 목록',
        path: 'households',
        available: true
      },
      {
        id: 'residents',
        label: '주민 목록',
        path: 'residents',
        available: true
      },
      {
        id: 'join-requests',
        label: '가입 요청',
        path: 'join-requests',
        available: true
      },
      {
        id: 'invitations',
        label: '승인 관리',
        path: 'invitations',
        available: true
      },
    ]
  },
  {
    id: 'banking',
    label: '통장 관리',
    icon: 'bank',
    children: [
      {
        id: 'transactions',
        label: '통장 거래 내역',
        path: 'banking/transactions',
        available: true
      },
      {
        id: 'monthly-payments',
        label: '월별 수납 현황',
        path: 'banking/monthly',
        available: true
      },
      {
        id: 'expense-list',
        label: '지출 내역',
        path: 'banking/expenses',
        available: true
      },
      {
        id: 'building-balances',
        label: '잔고·정산',
        path: 'banking/balances',
        available: true
      },
    ]
  },
  {
    id: 'billing',
    label: '관리비 부과',
    icon: 'receipt',
    path: 'billing/monthly',
    available: true
  },
  {
    id: 'accounting',
    label: '회계·정산',
    icon: 'closing',
    children: [
      {
        id: 'income-statement',
        label: '손익계산서',
        path: 'accounting/income-statement',
        available: true
      },
      {
        id: 'ledger',
        label: '계정별 원장',
        path: 'accounting/ledger',
        available: true
      },
      {
        id: 'account-settings',
        label: '계정과목 설정',
        path: 'accounting/accounts',
        available: true
      },
      {
        id: 'settlement',
        label: '정산 현황',
        path: 'accounting/settlement',
        available: true
      },
    ]
  },
  {
    id: 'vehicles',
    label: '차량 관리',
    icon: 'car',
    children: [
      {
        id: 'vehicle-list',
        label: '주민 차량',
        path: 'vehicles',
        available: true
      },
      {
        id: 'visitor-vehicles',
        label: '방문 차량',
        path: 'vehicles/visitors',
        available: true
      }
    ]
  },
  {
    id: 'notices',
    label: '공지사항',
    icon: 'notice',
    path: 'notices',
    available: true
  },
  {
    id: 'settings',
    label: '설정',
    icon: 'settings',
    path: 'settings',
    available: true
  },
];
