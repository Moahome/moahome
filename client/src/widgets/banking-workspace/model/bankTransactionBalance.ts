import type { AccountBalance } from '../api/bankingBalanceApiTypes';
import type { BankingTransaction } from '../api/bankingApiTypes';
import { NEW_EXPENSE_CHOICE } from '../constant/bankingOptions';
import type { TransactionBalance } from './bankTransactionBalanceTypes';

function netAmount(row: BankingTransaction) {
  return BigInt(row.amount) * (row.direction === 'EXPENSE' ? BigInt(-1) : BigInt(1));
}

/** 실제 통장 이동과 별도로 표시한 취소 수납 이력은 장부에 다시 합산하지 않습니다. */
function isLedgerMovement(row: BankingTransaction) {
  if (row.id.startsWith('receipt:'))
    return row.status === 'CONFIRMED';

  return row.status !== 'CANCELED' || (!row.transferCandidate && !row.transferId && row.sourceType !== 'MANUAL');
}

/** 통장별 월말 장부에서 전체 거래를 역순으로 차감해 검색·페이지에 관계없이 거래 당시 잔액을 구합니다. */
export function getTransactionBalances(
  rows: readonly BankingTransaction[],
  accounts: readonly AccountBalance[],
  asOf: string
) {
  const balances = new Map<string, TransactionBalance>();
  const byAccount = new Map<string, BankingTransaction[]>();
  for (const row of rows) {
    if (!isLedgerMovement(row) || row.date > asOf)
      continue;
    const accountRows = byAccount.get(row.accountId) ?? [];
    accountRows.push(row);
    byAccount.set(row.accountId, accountRows);
  }

  for (const [accountId, accountRows] of byAccount) {
    const account = accounts.find((value) => value.id === accountId);
    let balance = account?.calculatedBalance == null ? null : BigInt(account.calculatedBalance);
    const byDay = new Map<string, BankingTransaction[]>();
    for (const row of accountRows) {
      const dayRows = byDay.get(row.date) ?? [];
      dayRows.push(row);
      byDay.set(row.date, dayRows);
    }
    for (const date of [...byDay.keys()].sort().reverse()) {
      const day = byDay.get(date)!;
      const ordered = day.length === 1 || (day.every((row) => row.time) && new Set(day.map((row) => row.time)).size === day.length);
      const beforeObserved = account?.calculationSource === 'TRANSACTION_LEDGER' && date <= (account.calculationBasisDate ?? '');
      day.sort(compareBankingTransactions);
      // 시각이 겹치면 일 전체 이동은 역산하되 개별 순서를 추측하지 않고 은행이 준 잔액만 표시합니다.
      for (const row of day) {
        if (balance !== null && ordered && !beforeObserved)
          balances.set(row.id, {
            amount: balance,
            fromBank: false
          });
        else if (row.balance !== null && /^-?\d+$/.test(row.balance))
          balances.set(row.id, {
            amount: BigInt(row.balance),
            fromBank: true
          });
        if (balance !== null)
          balance -= netAmount(row);
      }
    }
  }

  return balances;
}

/** 화면 정렬과 누적 계산은 둘 다 같은 원본 거래 시각을 사용합니다. */
export function compareBankingTransactions(a: BankingTransaction, b: BankingTransaction) {
  return b.date.localeCompare(a.date) || (b.time ?? '').localeCompare(a.time ?? '') || b.id.localeCompare(a.id);
}

/** 현재 장부에 선택 거래를 날짜·시각순으로 반영해 업로드 표의 예상 잔액을 계산합니다. */
export function getImportTransactionBalances(
  account: AccountBalance | undefined,
  rows: readonly BankingTransaction[],
  alreadyCountedIds: readonly string[] | undefined,
  manualExpenseLinks: Record<string, string>
) {
  const current = account?.calculatedBalance == null ? null : BigInt(account.calculatedBalance);
  const rowBalances = new Map<string, TransactionBalance>();
  if (current === null || (rows.length > 0 && alreadyCountedIds === undefined))
    return rowBalances;

  const counted = new Set(alreadyCountedIds);
  let expected = current;
  // 날짜·시각이 같으면 파일에 들어온 순서를 유지합니다.
  const ordered = [...rows].sort((a, b) => a.date.localeCompare(b.date) || (a.time ?? '').localeCompare(b.time ?? ''));
  for (const row of ordered) {
    const manualExpense = manualExpenseLinks[row.id];
    const changesBalance = !counted.has(row.id) && !row.automaticTransfer && row.status !== 'CANCELED'
      && (!manualExpense || manualExpense === NEW_EXPENSE_CHOICE);
    // 장부에 이미 반영한 거래는 재가산하지 않고 기준 이전 거래의 포함 여부를 모르면 전체 예상을 비웁니다.
    if (changesBalance) {
      if (!account?.calculationBasisDate || row.date > account.calculationBasisDate) {
        expected += netAmount(row);
      } else if (account.calculationSource !== 'INITIAL_BALANCE') {
        rowBalances.clear();

        return rowBalances;
      }
    }
    rowBalances.set(row.id, {
      amount: expected,
      fromBank: false
    });
  }

  return rowBalances;
}
