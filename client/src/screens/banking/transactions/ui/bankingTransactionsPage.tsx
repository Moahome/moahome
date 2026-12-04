'use client';

import {
  BankingWorkspace,
  BankingIncomeAllocation
} from '@/widgets/banking-workspace';
import {
  PaymentDetail,
  ManualPayment,
  getBankingReceiptRows,
  usePaymentWorkspace
} from '@/widgets/payment-workspace';

export function BankingTransactionsPage({
  propertyId
}: { propertyId: string }) {
  const {
    ledger
  } = usePaymentWorkspace();

  return (
    <BankingWorkspace
      propertyId={propertyId}
      receiptRows={getBankingReceiptRows(ledger)}
      renderManualRegistration={(onClose, onCreated) => (
        <ManualPayment
          onClose={onClose}
          onCreated={onCreated}
        />
      )}
      renderReceiptDetail={(paymentId, onClose, onProcessed) => (
        <PaymentDetail
          key={paymentId}
          paymentId={paymentId}
          renderSupplement={(onBusyChange) => (
            <BankingIncomeAllocation
              propertyId={propertyId}
              paymentId={paymentId}
              onBusyChange={onBusyChange}
            />
          )}
          menuLabel={'통장 관리'}
          onClose={onClose}
          onProcessed={onProcessed}
        />
      )}
    />
  );
}
