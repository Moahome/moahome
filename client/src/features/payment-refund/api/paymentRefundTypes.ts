export interface RefundCandidate {
  paymentId: string;
  unitId: string;
  label: string;
  payer: string;
  date: string;
  amount: string;
  available: string;
  refunded: string;
}

export interface RefundMatch {
  propertyId: string;
  status: 'MATCHED' | 'NO_MATCH' | 'AMOUNT_MISMATCH' | 'AMBIGUOUS';
  candidate: RefundCandidate | null;
}

export interface RefundMatchInput {
  date: string;
  amount: string;
  payer: string;
}

export interface RefundSelection {
  automatic?: boolean;
  paymentId: string;
  requestId: string;
}

export interface SavedRefund {
  id: string;
  paymentId: string;
  unitId: string;
  buildingId: string | null;
  bankTransactionId: string;
  accountId: string;
  date: string;
  amount: string;
  status: 'ACTIVE' | 'CANCELED';
}

export interface RefundReceiptLedger {
  propertyId: string;
  payments: {
    id: string;
    status: string;
    receiptType?: string;
    unitId: string;
    payer: string;
  }[];
  units: {
    id: string;
    label: string;
  }[];
}
