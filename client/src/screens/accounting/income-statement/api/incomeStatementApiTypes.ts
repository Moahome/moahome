import type {
  IncomeGroup,
  IncomeStatementSource
} from '../model/incomeStatementTypes';
import type { MonthRange } from '@/shared/lib/month-range';

export interface CurrentBuildingBalanceResponse {
  propertyId: string;
  buildingId: string;
  asOf: string;
  balance: string | null;
}

export interface AccountingIssue {
  id: string;
  code: string;
  label: string;
  sourceName?: string;
  sourceContext?: string;
  amount: string;
  path: string;
  expenseId: string | null;
  revenueItemId: string | null;
}

export interface AccountingExpense {
  id: string;
  transactionId: string;
  date: string;
  name: string;
  amount: string;
  accountId: string | null;
  recognitionMonth: string | null;
  revision: number;
  transferCandidates?: AccountingTransferCandidate[];
  transferPaymentId?: string | null;
}

export interface AccountingTransferCandidate {
  paymentId: string;
  accountName: string;
  name: string;
  date: string;
  amount: string;
}

export interface AccountingRevenueItem {
  id: string;
  name: string;
  amount: string;
  recognized: boolean;
  revision: number;
  sourceContext?: string;
}

export interface AccountingAccount {
  id: string;
  code?: string;
  name: string;
  group: IncomeGroup | 'asset' | 'liability';
  systemKey: string | null;
  active?: boolean;
}

export interface IncomeStatementWorkspace extends IncomeStatementSource {
  propertyId: string;
  propertyName: string;
  generatedAt: string;
  range: MonthRange;
  canManage: boolean;
  completeness: 'NO_BILLING' | 'SETUP_REQUIRED' | 'BEFORE_START' | 'READY' | 'REVIEW_REQUIRED';
  configuration: { startMonth: string;
fiscalYearStartMonth: number } | null;
  issues: AccountingIssue[];
  expenses: AccountingExpense[];
  revenueItems: AccountingRevenueItem[];
  accounts: AccountingAccount[];
  buildings: { id: string;
name: string;
deleted?: boolean }[];
  receivables?: AccountingReceivable[];
  otherIncomes?: AccountingOtherIncome[];
  households?: AccountingHouseholdBalance[];
}

export interface AccountingHouseholdBalance {
  unitId: string;
  label: string;
  receivableAccountId: string;
  advanceAccountId: string;
  /** 102 세대 잔액: 미납은 양수, 과납은 음수입니다. */
  receivable: string;
  /** 이전 응답과의 호환 필드이며 현재 서버는 0을 반환합니다. */
  advance: string;
  path: string;
}

export interface AccountingOtherIncome {
  id: string;
  transactionId: string;
  date: string;
  name: string;
  amount: string;
  accountId: string;
}

export interface AccountingReceivable {
  id: string;
  accountCode: string;
  name: string;
  date: string;
  counterparty: string;
  amount: string;
  received: string;
  remaining: string;
  path: string;
}

export interface IncomeStatementQuery {
  propertyId: string;
  startMonth?: string;
  endMonth?: string;
  buildingId?: string;
  signal?: AbortSignal;
}

export interface ConfigureAccountingRequest {
  startMonth: string;
  fiscalYearStartMonth: number;
}

export interface ReviewAccountingRevenueRequest {
  recognized: boolean;
  expectedRevision: number;
  reason?: string;
}
