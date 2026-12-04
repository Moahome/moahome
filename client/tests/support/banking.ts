import type { BalanceWorkspace } from '../../src/widgets/banking-workspace/api/bankingBalanceApiTypes';

export function emptyBankingBalanceFixture(requestUrl: string): BalanceWorkspace {
  const url = new URL(requestUrl);

  return {
    propertyId: url.pathname.split('/')[3],
    month: url.searchParams.get('month') ?? '2026-10',
    cutoffDate: null,
    bankBalance: null,
    bankAsOf: null,
    accounts: [],
    buildings: [],
    entries: [],
    externals: [],
    incomes: [],
    pending: []
  };
}
