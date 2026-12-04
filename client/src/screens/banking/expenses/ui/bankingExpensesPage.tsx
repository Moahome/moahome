'use client';

import { BankingWorkspace } from '@/widgets/banking-workspace';
import {
  getBankingReceiptRows,
  usePaymentWorkspace
} from '@/widgets/payment-workspace';

export function BankingExpensesPage({
  propertyId
}: { propertyId: string }) {
  const {
    ledger
  } = usePaymentWorkspace();

  return (
    <BankingWorkspace
      propertyId={propertyId}
      view={'expenses'}
      receiptRows={getBankingReceiptRows(ledger)}
    />
  );
}
