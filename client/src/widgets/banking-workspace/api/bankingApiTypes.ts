import type {
  ExpenseAccountOption,
  TransferAllocationPart,
  BankingAllocation,
  ExpenseDraft
} from '@/entities/banking';

export type BankingExpense = ExpenseDraft & {
  id: string;
  manualBankLinked?: boolean;
  refundUnitLabel?: string | null;
  refundPayer?: string | null;
};

export type BankingTransaction = {
  id: string;
  sourceType?: 'BANK_IMPORT' | 'MANUAL' | 'TRANSFER_AUTO' | 'TRANSFER_MANUAL';
  accountId: string;
  date: string;
  time: string | null;
  payer: string;
  memo: string | null;
  amount: string;
  balance: string | null;
  direction: 'INCOME' | 'EXPENSE';
  ruleKey: string;
  transferCandidate?: boolean;
  transferId?: string | null;
  transferAccountId?: string | null;
  automaticTransfer?: boolean;
  transferAllocations?: TransferAllocationPart[];
  paymentId: string | null;
  status: string;
  unitId: string;
  unitLabel: string;
  expense: BankingExpense | null;
  incomeAllocation?: BankingExpense | null;
  receiptType?: 'HOUSEHOLD' | 'OTHER' | null;
};

export type ManualExpenseInput = Omit<ExpenseDraft, 'saveAsRule'> & {
  id: string;
  accountId: string;
  date: string;
  amount: string;
};

export type BankImportSupport = {
  enabled: boolean;
  extensions: string[];
  message: string;
};

export type BankingAccount = {
  id: string;
  bankName: string;
  bankCode?: string;
  importSupport?: BankImportSupport;
  last4: string;
  alias: string | null;
  isPrimary: boolean;
  status: string;
  availableFrom?: string | null;
  closedOn?: string | null;
  hasHistory?: boolean;
};

export type BankingWorkspaceData = {
  expenseRevisions?: Record<string, number>;
  deletionGroups?: {
    id: string;
    transactionIds: string[];
    requiresCancellation: boolean;
  }[];
  accounts?: BankingAccount[];
  expenseAccounts?: ExpenseAccountOption[];
  propertyId: string;
  asOf: string;
  buildings: {
    id: string;
    label: string;
  }[];
  units: {
    id: string;
    label: string;
    residentNames?: string[];
  }[];
  rows: BankingTransaction[];
  rules: {
    key: string;
    accountId: string;
    category: string;
    accountCode?: string | null;
    mode: ExpenseDraft['mode'];
    allocations: BankingAllocation[];
  }[];
};

export type BankingPreview = {
  propertyId: string;
  rows: BankingTransaction[];
  duplicateCount: number;
  beforeCutoffCount: number;
  alreadyCountedIds?: string[];
  period?: {
    from: string;
    to: string;
  } | null;
};

export type BankingSelection = {
  id: string;
  manualExpenseId?: string;
  automaticRefund?: boolean;
  refundPaymentId?: string;
  refundRequestId?: string;
  unitId?: string;
  incomeCategory?: string;
  incomeNote?: string;
  expense?: BankingExpenseInput;
  incomeAllocation?: ExpenseDraft;
  transfer?: boolean;
  transferAccountId?: string;
  matchTransferId?: string;
  transferAllocations?: TransferAllocationPart[];
};

export type BankingExpenseInput = ExpenseDraft & {
  separateExpense?: boolean;
  expenseRevision?: number;
};

export type {
  BankingAllocation,
  ExpenseDraft
} from '@/entities/banking';

export interface BankTransferInput {
  id: string;
  outgoingId: string;
  incomingId: string;
}

export interface BankTransferFromTransactionInput {
  id: string;
  transactionId: string;
  counterpartAccountId: string;
  allocations?: TransferAllocationPart[];
}

export interface BankTransferAllocationsInput {
  allocations: TransferAllocationPart[];
}
