import type {
  BalanceWorkspace,
  BankingWorkspaceData
} from '@/widgets/banking-workspace';
import type { PreviewLedger } from '@/widgets/payment-workspace';

export interface MonthlySettlementSnapshot {
  propertyId: string;
  month: string;
  generatedAt: string;
  banking: BankingWorkspaceData;
  balances: BalanceWorkspace;
  payments: PreviewLedger & { propertyId: string };
  closing?: MonthlySettlementClosing;
}

export type SettlementAction = 'CLOSE' | 'REOPEN';
export type SettlementCheckCode = 'classification' | 'accounts' | 'buildings';

export interface SettlementCheck {
  code: SettlementCheckCode;
  count: number;
  blocking: boolean;
}

export interface SettlementEvent {
  revision: number;
  action: SettlementAction;
  actorName: string;
  actedAt: string;
  reason: string | null;
}

export interface MonthlySettlementClosing {
  revision: number;
  closed: boolean;
  locked: boolean;
  canManage: boolean;
  canClose: boolean;
  canReopen: boolean;
  latestClosedMonth: string | null;
  reportRevision: number | null;
  checks: SettlementCheck[];
  history: SettlementEvent[];
}

export interface SettlementActionRequest {
  action: SettlementAction;
  requestId: string;
  revision: number;
  reason?: string;
}

export interface SettlementActionResult {
  revision: number;
  action: SettlementAction;
}
