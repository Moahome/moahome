import { getReceiptReportDocument } from '../src/widgets/payment-workspace/model/receiptReport';
import {
  expect,
  test
} from '@playwright/test';
import {
  filterMonthlyPreviewRows,
  addPreviewManual,
  cancelPreviewPayment,
  confirmPreviewPayment,
  confirmCumulativePreviewPayment,
  getConfirmedUnitReceipts,
  getCumulativePreviewBalance,
  getReceiptRefundBalance,
  getPreviewChargeLabel,
  getPreviewDueDate,
  getMonthlyBadgeStatus,
  getMonthlyPreviewRows,
  getMonthlyPreviewIncome,
  getPreviewBilledUnits,
  getPreviewOutstanding,
  getPreviewReceivables,
  importPreviewPayments,
  isPreviewDate,
  linkPreviewPayment,
  recommendPreviewAllocation
} from '../src/widgets/payment-workspace/model/paymentPreview';
import {
  createPaymentSample,
  getImportSample
} from '../src/widgets/payment-workspace/model/paymentSample';
import {
  parseBankPreviewCsv,
  readBankPreviewFile
} from '../src/widgets/payment-workspace/model/bankImportPreview';


test('도입 잔액 예시는 미납·기존 선납을 반영하고 신규 입금 합계를 늘리지 않음', () => {
  const ledger = {
    asOf: '2026-10-31',
    accounts: [],
    units: [101, 102, 103, 104].map((n) => ({
      id: String(n),
      label: `${n}호`,
      status: 'ACTIVE' as const
    })),
    charges: [
      {
        id: 'opening101',
        unitId: '101',
        month: '2026-09',
        amount: '100000',
        status: 'ISSUED' as const,
        chargeType: 'OPENING_RECEIVABLE' as const
      },
      ...[101, 102, 103, 104].map((n) => ({
        id: `monthly${n}`,
        unitId: String(n),
        month: '2026-10',
        amount: '50000',
        status: 'ISSUED' as const
      }))
    ],
    payments: [],
    history: [],
    openingCredits: [
      {
        id: 'credit102',
        unitId: '102',
        date: '2026-09-30',
        amount: '30000',
        allocations: [{
          chargeId: 'monthly102',
          amount: '30000'
        }]
      },
      {
        id: 'credit103',
        unitId: '103',
        date: '2026-09-30',
        amount: '80000',
        allocations: [{
          chargeId: 'monthly103',
          amount: '50000'
        }]
      }
    ]
  };
  const rows = getMonthlyPreviewRows(ledger, '2026-10');
  expect(rows.map((r) => r.balance)).toEqual([BigInt(150000), BigInt(20000), BigInt(0), BigInt(50000)]);
  expect(rows.map((r) => r.billed)).toEqual([BigInt(50000), BigInt(50000), BigInt(50000), BigInt(50000)]);
  expect(rows.find((r) => r.unitId === '103')!.prepaid).toBe(BigInt(30000));
  expect(getMonthlyPreviewIncome(ledger, '2026-10').total).toBe(BigInt(0));
  expect(getPreviewOutstanding(ledger, ledger.charges.find((c) => c.id === 'monthly103')!)).toBe(BigInt(0));
  expect(getCumulativePreviewBalance(ledger, '102').received).toBe(BigInt(0));
});

test('당월 고지 인계는 초기 미수를 신규 관리비로 다시 부과하지 않음', () => {
  const ledger = {
    asOf: '2026-10-17',
    accounts: [],
    units: [{
      id: '101',
      label: '101호',
      status: 'ACTIVE' as const
    }],
    charges: [{
      id: 'opening',
      unitId: '101',
      month: '2026-10',
      amount: '75000',
      status: 'ISSUED' as const,
      chargeType: 'OPENING_RECEIVABLE' as const
    }],
    payments: [],
    history: []
  };
  const row = getMonthlyPreviewRows(ledger, '2026-10')[0];
  expect(row.billed).toBe(BigInt(0));expect(row.carry).toBe(BigInt(75000));expect(row.balance).toBe(BigInt(75000));
  expect(getMonthlyPreviewRows(ledger, '2026-09')).toEqual([]);
});

test('납부기한은 실제 월말이며 잘못된 날짜는 보정하지 않음', () => {
  for (const [month, date] of [['2026-10', '31'], ['2026-11', '30'], ['2026-02', '28'], ['2028-02', '29']]) {
    expect(getPreviewDueDate(month)).toBe(`${month}-${date}`);
  }
  expect(isPreviewDate('2026-02-29')).toBe(false);
  expect(isPreviewDate('2028-02-29')).toBe(true);
  expect(() => getPreviewDueDate('2026-13')).toThrow();
});

test('추천은 원장을 변경하지 않고 여러 달에 반영한 확정 결과만 납부 합계에 포함', () => {
  const ledger = createPaymentSample();
  const bank = ledger.payments.find((payment) => payment.id === 'b1')!;
  const draft = recommendPreviewAllocation(ledger, bank, '101');
  expect(draft.allocations).toEqual([{
    chargeId: 'c10109',
    amount: '30000'
  }, {
    chargeId: 'c10110',
    amount: '50000'
  }]);
  expect(getPreviewReceivables(ledger, '101')).toHaveLength(2);
  const confirmed = confirmPreviewPayment(ledger, bank.id, draft);
  expect(getPreviewReceivables(confirmed, '101')).toEqual([]);
  expect(ledger.payments.find((payment) => payment.id === 'b1')?.status).toBe('PENDING');
  expect(() => confirmPreviewPayment(confirmed, bank.id, draft)).toThrow('확인 필요');
});

test('취소·공실 제외·0원·음수 청구를 배분하지 않고 현재 공실의 과거 유효 청구는 보존', () => {
  const ledger = createPaymentSample();
  ledger.charges.push(
    {
      id: 'zero',
      unitId: '101',
      month: '2026-08',
      amount: '0',
      status: 'ISSUED'
    },
    {
      id: 'negative',
      unitId: '101',
      month: '2026-07',
      amount: '-10000',
      status: 'ISSUED'
    },
    {
      id: 'old-vacant',
      unitId: '401',
      month: '2026-09',
      amount: '20000',
      status: 'ISSUED'
    }
  );
  expect(getPreviewReceivables(ledger, '101').map((charge) => charge.id)).toEqual(['c10109', 'c10110']);
  expect(getPreviewReceivables(ledger, '401').map((charge) => charge.id)).toEqual(['old-vacant']);
  expect(getPreviewReceivables(ledger, '501')).toEqual([]);
  expect(getPreviewChargeLabel(ledger, ledger.charges.find((charge) => charge.id === 'zero')!)).toBe('정산 정책 확인 필요');
  for (const [unitId, chargeId] of [['401', 'c40110'], ['501', 'c50110'], ['101', 'zero'], ['101', 'negative']]) {
    expect(() => confirmPreviewPayment(ledger, 'b3', {
      unitId,
      allocations: [{
        chargeId,
        amount: '1'
      }]
    })).toThrow('반영할 수 없는');
  }
});

test('최신 청구 잔액·세대·입금 한도를 검증하고 미배분액은 청구에 억지로 반영하지 않음', () => {
  const ledger = createPaymentSample();
  expect(() => confirmPreviewPayment(ledger, 'b1', {
    unitId: '101',
    allocations: [{
      chargeId: 'c10109',
      amount: '30001'
    }]
  })).toThrow('청구액');
  expect(() => confirmPreviewPayment(ledger, 'b1', {
    unitId: '202',
    allocations: [{
      chargeId: 'c10109',
      amount: '1'
    }]
  })).toThrow('반영할 수 없는');
  expect(() => confirmPreviewPayment(ledger, 'b1', {
    unitId: '202',
    allocations: [{
      chargeId: 'c20209',
      amount: '40000'
    }, {
      chargeId: 'c20210',
      amount: '50000'
    }]
  })).toThrow('입금액');
  const next = confirmPreviewPayment(ledger, 'b1', {
    unitId: '101',
    allocations: [{
      chargeId: 'c10110',
      amount: '50000'
    }]
  });
  expect(next.payments.find((payment) => payment.id === 'b1')?.amount).toBe('80000');
  expect(getPreviewOutstanding(next, next.charges.find((charge) => charge.id === 'c10109')!)).toBe(BigInt(30000));
});

test('중복 의심 입금은 연결 또는 명시적인 별도 거래 사유가 필요하고 잘못된 계좌·날짜 연결은 거부', () => {
  const ledger = createPaymentSample();
  expect(() => confirmPreviewPayment(ledger, 'b5', {
    unitId: '302',
    allocations: []
  })).toThrow('기존 수동 수납');
  const linked = linkPreviewPayment(ledger, 'b5', 'm1');
  expect(linked.payments.find((payment) => payment.id === 'm1')?.source).toBe('MANUAL');
  expect(linked.payments.filter((payment) => payment.status === 'CONFIRMED')).toHaveLength(4);
  expect(getPreviewReceivables(linked, '302')).toEqual([]);
  for (const patch of [{
    accountId: 'a2'
  }, {
    date: '2026-10-11'
  }, {
    unitId: '101'
  }, {
    amount: '60001'
  }]) {
    const wrong = {
      ...ledger,
      payments: ledger.payments.map((payment) => payment.id === 'b5' ? {
        ...payment,
        ...patch
      } : payment)
    };
    expect(() => linkPreviewPayment(wrong, 'b5', 'm1')).toThrow('일치');
  }
});

test('반복 취소는 최초 이력을 보존하고 연결했던 은행 원본을 다시 검토하게 함', () => {
  const ledger = linkPreviewPayment(createPaymentSample(), 'b5', 'm1');
  const canceled = cancelPreviewPayment(ledger, 'm1', '세대 오매칭');
  const twice = cancelPreviewPayment(canceled, 'm1', '재시도');
  expect(twice).toBe(canceled);
  expect(getPreviewOutstanding(twice, twice.charges.find((charge) => charge.id === 'c30210')!)).toBe(BigInt(60000));
  expect(twice.payments.find((payment) => payment.id === 'm1')?.allocations).toHaveLength(1);
  expect(twice.payments.find((payment) => payment.id === 'b5')?.status).toBe('PENDING');
});

test('수동 입력의 계좌·날짜·정수 범위를 검증하고 샘플 재업로드는 중복 생성하지 않음', () => {
  const ledger = createPaymentSample();
  const input = {
    id: 'new',
    accountId: 'a1',
    unitId: '101',
    date: '2026-10-15',
    payer: '확인자',
    amount: '30000'
  };
  for (const patch of [{
    accountId: ''
  }, {
    date: '2026-02-30'
  }, {
    amount: '1.5'
  }, {
    amount: '1e3'
  }, {
    amount: '0'
  }, {
    amount: '1000000000000000'
  }]) {
    expect(() => addPreviewManual(ledger, {
      ...input,
      ...patch
    })).toThrow();
  }
  const next = importPreviewPayments(importPreviewPayments(ledger, getImportSample()), getImportSample());
  expect(next.payments.filter((payment) => payment.id === 'b6')).toHaveLength(1);
});

test('월별 미수는 확정 입금 전액을 누적하고 취소 후 다음 달 이월을 반영', () => {
  const ledger = createPaymentSample();
  ledger.charges.push({
    id: 'c10111',
    unitId: '101',
    month: '2026-11',
    amount: '50000',
    status: 'ISSUED'
  });
  const draft = {
    unitId: '101',
    allocations: [{
      chargeId: 'c10110',
      amount: '50000'
    }]
  };
  const next = confirmPreviewPayment(ledger, 'b1', draft);
  const october = getMonthlyPreviewRows(next, '2026-10').find((row) => row.unitId === '101')!;
  expect(october.carry).toBe(BigInt(30000));
  expect(october.billed).toBe(BigInt(50000));
  expect(october.applied).toBe(BigInt(80000));
  expect(october.balance).toBe(BigInt(0));
  expect(getMonthlyPreviewRows(next, '2026-11').find((row) => row.unitId === '101')?.carry).toBe(october.balance);
  const canceled = cancelPreviewPayment(next, 'b1', '확인 정정');
  expect(getMonthlyPreviewRows(canceled, '2026-11').find((row) => row.unitId === '101')?.carry).toBe(BigInt(80000));
});

test('CSV는 따옴표 안의 쉼표·줄바꿈을 보존하고 미완성 따옴표는 거부', () => {
  expect(parseBankPreviewCsv('\uFEFF입금일,입금액,입금자명\r\n2026-10-15,"30,000","101호\n관리비"'))
    .toEqual([['입금일', '입금액', '입금자명'], ['2026-10-15', '30,000', '101호\n관리비']]);
  expect(() => parseBankPreviewCsv('입금일,입금액\n"2026-10-15,30000')).toThrow('따옴표');
});

test('거래 파일은 확정 전 원장을 바꾸지 않고 재업로드에 같은 거래 키를 사용', async () => {
  const ledger = createPaymentSample();
  const file = new File(['입금일,입금액,입금자명\n2026-10-15,"30,000",101호관리비'], 'transactions.csv');
  const first = await readBankPreviewFile(file, ledger);
  const second = await readBankPreviewFile(file, ledger);
  expect(first[0].id).toBe(second[0].id);
  expect(first[0].amount).toBe('30000');
  expect(first[0].status).toBe('PENDING');
  expect(ledger.payments.some((payment) => payment.id === first[0].id)).toBe(false);
  await expect(readBankPreviewFile(new File(['입금일,입금액,입금자명\n2026-02-30,50000,101호'], 'invalid.csv'), ledger)).rejects.toThrow('입금일');
});


test('초과 납부는 미수금을 음수로 만들지 않고 선입금 잔액으로 남기며 음수 부과액과 구분', () => {
  const sample=createPaymentSample();
  const ledger={
    ...sample,
    charges:sample.charges.filter((charge)=>charge.id!=='c10109')
  };
  const receipt=confirmPreviewPayment(ledger,'b1',{
    unitId:'101',
    allocations:[{
      chargeId:'c10110',
      amount:'50000'
    }]
  });
  const row=getMonthlyPreviewRows(receipt,'2026-10').find((item)=>item.unitId==='101')!;
  expect(row.balance).toBe(BigInt(0));expect(row.prepaid).toBe(BigInt(50000));
  const adjusted={
    ...receipt,
    charges:[...receipt.charges,{
      id: 'c10111',
      unitId: '101',
      month: '2026-11',
      amount: '50000',
      status: 'ISSUED' as const
    },{
      id:'negative',
      unitId:'101',
      month:'2026-10',
      amount:'-1000',
      status:'ISSUED' as const
    }]
  };
  const pending=getMonthlyPreviewRows(adjusted,'2026-10').find((item)=>item.unitId==='101')!;
  expect(pending.settlementAmount).toBe(-BigInt(1000));
  expect(pending.status).toBe('정산 확인 필요');
  expect(pending.prepaid).toBe(BigInt(50000));
  expect(getMonthlyBadgeStatus(pending)).toBe('정산 확인 필요');
  expect(getMonthlyPreviewRows(adjusted,'2026-11').find((item)=>item.unitId==='101')!.settlementPending).toBe(true);
});


test('세대 명부가 더 많아도 해당 월의 실제 부과 대상 20세대만 조회하고 취소·공실 제외·과거 세대는 제외', () => {
  const sample = createPaymentSample();
  const ledger = {
    ...sample,
    units: Array.from({
      length: 25
    }, (_, index) => ({
      id: `unit-${index}`,
      label: `${index + 101}호`,
      status: 'ACTIVE' as const
    })),
    charges: Array.from({
      length: 24
    }, (_, index) => ({
      id: `charge-${index}`,
      unitId: `unit-${index}`,
      month: index === 23 ? '2026-09' : '2026-10',
      amount: '50000',
      status: index < 20 || index === 23 ? 'ISSUED' as const : index === 20 ? 'CANCELED' as const : 'EXCLUDED_VACANT' as const
    })),
    payments: []
  };
  expect(getPreviewBilledUnits(ledger, '2026-10').map((unit) => unit.id)).toEqual(ledger.units.slice(0, 20).map((unit) => unit.id));
  expect(getMonthlyPreviewRows(ledger, '2026-10')).toHaveLength(20);
  expect(getMonthlyPreviewRows(ledger, '2026-11')).toEqual([]);
  expect(getMonthlyPreviewRows(ledger, '2026-09').map((row) => row.unitId)).toEqual(['unit-23']);
  // 부과 금액 자체가 0원·음수인 유효 청구는 공실 제외와 다르므로 정산 확인 대상으로 보존합니다.
  ledger.charges[0].amount = '0';
  ledger.charges[1].amount = '-1000';
  const rows = getMonthlyPreviewRows(ledger, '2026-10');
  expect(rows).toHaveLength(20);
  expect(rows.slice(0, 2).every((row) => row.status === '정산 확인 필요')).toBe(true);
});


test('같은 달 두 입금을 전액 누적하고 완납 이후 입금도 선입금으로 확정', () => {
  const sample = createPaymentSample();
  const base = sample.payments.find((payment) => payment.id === 'b1')!;
  const ledger = {
    ...sample,
    charges: sample.charges.filter((charge) => charge.id === 'c10110'),
    payments: [
      {
        ...base,
        id: 'first',
        date: '2026-10-06',
        amount: '50000'
      },
      {
        ...base,
        id: 'second',
        date: '2026-10-13',
        amount: '50000'
      }
    ]
  };
  const first = confirmCumulativePreviewPayment(ledger, 'first', {
    unitId: '101'
  });
  const both = confirmCumulativePreviewPayment(first, 'second', {
    unitId: '101'
  });
  expect(both.payments.every((payment) => payment.status === 'CONFIRMED')).toBe(true);
  expect(both.payments.find((payment) => payment.id === 'second')!.allocations).toEqual([]);
  expect(getCumulativePreviewBalance(both, '101')).toEqual({
    billed: BigInt(50000),
    received: BigInt(100000),
    refunded: BigInt(0),
    openingCredit: BigInt(0),
    balance: BigInt(0),
    prepaid: BigInt(50000)
  });
  const nextMonth = {
    ...both,
    charges: [...both.charges, {
      ...both.charges[0],
      id: 'next',
      month: '2026-11'
    }]
  };
  expect(getMonthlyPreviewRows(nextMonth, '2026-10')[0].prepaid).toBe(BigInt(50000));
  const next = getMonthlyPreviewRows(nextMonth, '2026-11')[0];
  expect(next.applied).toBe(BigInt(50000));expect(next.balance).toBe(BigInt(0));expect(next.prepaid).toBe(BigInt(0));
});

test('8~10월 매달 5만 원을 납부하면 완납이며 누락된 수납과 부족분만 미수로 남음', () => {
  const ledger = createPaymentSample();
  const unitId = ledger.units[0].id;
  ledger.units = [ledger.units[0]];
  ledger.charges = ['08', '09', '10'].map((month) => ({
    id: `bill-${month}`,
    unitId,
    month: `2026-${month}`,
    amount: '50000',
    status: 'ISSUED'
  }));
  ledger.payments = ['08', '09', '10'].map((month) => ({
    id: `receipt-${month}`,
    unitId,
    date: `2026-${month}-15`,
    amount: '50000',
    payer: '검증입금',
    status: 'CONFIRMED',
    source: 'BANK_IMPORT',
    accountId: ledger.accounts[0].id,
    reason: '',
    allocations: []
  }));
  const paid = getMonthlyPreviewRows(ledger, '2026-10')[0];
  expect(paid).toMatchObject({
    carry: BigInt(0),
    applied: BigInt(50000),
    balance: BigInt(0),
    status: '납부완료'
  });
  const missingSeptember = getMonthlyPreviewRows({
    ...ledger,
    payments: ledger.payments.filter((payment) => payment.id !== 'receipt-09')
  }, '2026-10')[0];
  expect(missingSeptember).toMatchObject({
    carry: BigInt(50000),
    applied: BigInt(50000),
    balance: BigInt(50000),
    status: '미납'
  });
  const shortOctober = getMonthlyPreviewRows({
    ...ledger,
    payments: ledger.payments.map((payment) => payment.id === 'receipt-10' ? {
      ...payment,
      amount: '10000'
    } : payment)
  }, '2026-10')[0];
  expect(shortOctober).toMatchObject({
    carry: BigInt(0),
    applied: BigInt(10000),
    balance: BigInt(40000),
    status: '일부납부'
  });
});

test('기타 입금은 세대 누적 잔액·월별 수납·청구 배분 합계에서 제외', () => {
  const ledger = createPaymentSample();
  const unitId = ledger.units[0].id;
  const baseline = getMonthlyPreviewRows(ledger, '2026-10');
  const balance = getCumulativePreviewBalance(ledger, unitId);
  const outstanding = getPreviewOutstanding(ledger, ledger.charges[0]);
  // 잘못된 참조가 섞인 테스트 입력에서도 OTHER를 세대 수납으로 합산하지 않습니다. 실제 API는 이 응답을 거부합니다.
  ledger.payments.push({
    ...ledger.payments[0],
    id: 'other-income',
    status: 'CONFIRMED',
    receiptType: 'OTHER',
    unitId,
    amount: '999999',
    incomeCategory: '예금이자',
    allocations: [{
      chargeId: ledger.charges[0].id,
      amount: '1000'
    }]
  });
  expect(getMonthlyPreviewRows(ledger, '2026-10')).toEqual(baseline);
  expect(getCumulativePreviewBalance(ledger, unitId)).toEqual(balance);
  expect(getPreviewOutstanding(ledger, ledger.charges[0])).toEqual(outstanding);
});

test('월별 실제 입금은 일부납부·선입금을 전액 포함하고 기타·세대 합계가 전체와 일치', () => {
  const ledger = createPaymentSample();
  const base = ledger.payments[0];
  ledger.payments = [
    {
      ...base,
      id: 'partial',
      status: 'CONFIRMED',
      date: '2026-10-01',
      amount: '10000',
      allocations: []
    },
    {
      ...base,
      id: 'prepaid',
      status: 'CONFIRMED',
      date: '2026-10-15',
      amount: '80000',
      allocations: []
    },
    {
      ...base,
      id: 'other',
      status: 'CONFIRMED',
      receiptType: 'OTHER',
      unitId: '',
      date: '2026-10-15',
      amount: '94178',
      allocations: []
    },
    ...(['PENDING', 'ON_HOLD', 'CANCELED', 'LINKED'] as const).map((status) => ({
      ...base,
      id: status,
      status,
      amount: '999999'
    })),
    {
      ...base,
      id: 'previous',
      status: 'CONFIRMED',
      date: '2026-09-30',
      amount: '500'
    },
    {
      ...base,
      id: 'future',
      status: 'CONFIRMED',
      date: '2026-10-31',
      amount: '999999'
    }
  ];
  const actual = getMonthlyPreviewIncome(ledger, '2026-10');
  expect(actual).toEqual({
    household: BigInt(90000),
    other: BigInt(94178),
    total: BigInt(184178),
    otherCount: 1
  });
  expect(actual.total).toEqual(actual.household + actual.other);
  expect(getMonthlyPreviewIncome({
    ...ledger,
    charges: []
  }, '2026-10')).toEqual(actual);
  expect(getMonthlyPreviewIncome(ledger, '2026-11').total).toEqual(BigInt(0));
});


test('부과 없는 선입금 세대도 월말 잔액으로 표시하며 취소·미확정·미래·기타 입금은 제외', () => {
  const sample = createPaymentSample();
  const units = Array.from({
    length: 6
  }, (_, index) => ({
    id: `prepaid-${index}`,
    label: `${101 + index}호`,
    status: 'ACTIVE' as const,
    representativeName: `대표 ${index}`,
    buildingName: '102동'
  }));
  const receipt = sample.payments[0];
  const ledger = {
    ...sample,
    units,
    charges: [],
    payments: units.map((unit, index) => ({
      ...receipt,
      id: `payment-${index}`,
      unitId: unit.id,
      date: index === 3 ? '2026-11-01' : '2026-10-10',
      amount: '70000',
      status: (['CONFIRMED', 'CANCELED', 'PENDING', 'CONFIRMED', 'CONFIRMED', 'ON_HOLD'] as const)[index],
      receiptType: index === 4 ? 'OTHER' as const : 'HOUSEHOLD' as const,
      allocations: []
    })),
    openingCredits: [{
      id: 'opening-prepaid',
      unitId: units[1].id,
      date: '2026-09-30',
      amount: '30000',
      allocations: []
    }]
  };
  const rows = getMonthlyPreviewRows(ledger, '2026-10');
  expect(rows.map((row) => row.unitId)).toEqual([units[0].id, units[1].id]);
  expect(rows.map((row) => row.prepaid)).toEqual([BigInt(70000), BigInt(30000)]);
  expect(rows.map((row) => row.status)).toEqual(['선입금', '선입금']);
  expect(rows.every((row) => row.billed === BigInt(0) && row.applied === BigInt(0) && row.balance === BigInt(0))).toBe(true);
  expect(filterMonthlyPreviewRows(rows, {
    query: '대표 0',
    building: '102동',
    status: '선입금'
  })).toHaveLength(1);
  expect(getMonthlyPreviewIncome(ledger, '2026-10').household).toBe(BigInt(70000));
  expect(getMonthlyPreviewRows({
    ...ledger,
    charges: [{
      id: 'new-charge',
      unitId: units[0].id,
      month: '2026-11',
      amount: '50000',
      status: 'ISSUED'
    }]
  }, '2026-11').find((row) => row.unitId === units[0].id)).toMatchObject({
    prepaid: BigInt(20000),
    status: '납부완료'
  });
});


test('완납 후 잔액이 남으면 납부완료 집계를 유지하고 선입금 배지를 표시한다', () => {
  const ledger = createPaymentSample();
  const unitId = ledger.units[0].id;
  ledger.units = [ledger.units[0]];
  ledger.charges = ['10', '11', '12'].map((month) => ({
    id: `charge-${month}`,
    unitId,
    month: `2026-${month}`,
    amount: '50000',
    status: 'ISSUED' as const
  }));
  ledger.payments = [{
    id: 'prepaid',
    unitId,
    date: '2026-10-15',
    amount: '120000',
    payer: '검증입금',
    status: 'CONFIRMED',
    source: 'BANK_IMPORT',
    accountId: ledger.accounts[0].id,
    reason: '',
    allocations: []
  }];
  const october = getMonthlyPreviewRows(ledger, '2026-10')[0];
  expect(october.prepaid).toBe(BigInt(70000));
  expect(october.status).toBe('납부완료');
  expect(getMonthlyBadgeStatus(october)).toBe('선입금');
  const november = getMonthlyPreviewRows(ledger, '2026-11')[0];
  expect(getMonthlyBadgeStatus(november)).toBe('선입금');
  expect(november).toMatchObject({
    carry: BigInt(-70000),
    applied: BigInt(50000),
    balance: BigInt(0),
    prepaid: BigInt(20000),
    status: '납부완료'
  });
  const december = getMonthlyPreviewRows(ledger, '2026-12')[0];
  expect(getMonthlyBadgeStatus(december)).toBe('일부납부');
  expect(december).toMatchObject({
    carry: BigInt(-20000),
    applied: BigInt(20000),
    balance: BigInt(30000),
    prepaid: BigInt(0),
    status: '일부납부'
  });
  const exhausted = {
    ...ledger,
    payments: ledger.payments.map((row) => ({
      ...row,
      amount: '100000'
    }))
  };
  const fullyApplied = getMonthlyPreviewRows(exhausted, '2026-11')[0];
  expect(getMonthlyBadgeStatus(fullyApplied)).toBe('납부완료');
  expect(fullyApplied).toMatchObject({
    carry: BigInt(-50000),
    prepaid: BigInt(0),
    balance: BigInt(0),
    status: '납부완료'
  });
  const currentCredit = {
    ...ledger,
    payments: [],
    openingCredits: [{
      id: 'initial',
      unitId,
      date: '2026-10-15',
      amount: '120000',
      allocations: []
    }]
  };
  expect(getMonthlyPreviewRows(currentCredit, '2026-10')[0].carry).toBe(BigInt(0));
  expect(getMonthlyPreviewRows(currentCredit, '2026-11')[0].carry).toBe(BigInt(-70000));
  const canceled = {
    ...ledger,
    payments: ledger.payments.map((row) => ({
      ...row,
      status: 'CANCELED' as const
    }))
  };
  expect(getMonthlyPreviewRows(canceled, '2026-11')[0].carry).toBe(BigInt(50000));
});


test('세대 입금 보고서는 월말·연도·유효 상태를 적용하고 입금 전액을 정확히 합산한다', () => {
  const ledger = createPaymentSample();
  const source = ledger.payments[0];
  ledger.payments = [
    {
      ...source,
      id: 'old',
      unitId: '101',
      date: '2025-12-31',
      amount: '50000',
      status: 'OPENING'
    },
    {
      ...source,
      id: 'valid',
      unitId: '101',
      date: '2026-11-30',
      amount: '9007199254740991',
      status: 'CONFIRMED'
    },
    {
      ...source,
      id: 'valid2',
      unitId: '101',
      date: '2026-11-02',
      amount: '9',
      status: 'CONFIRMED'
    },
    {
      ...source,
      id: 'canceled',
      unitId: '101',
      date: '2026-11-20',
      status: 'CANCELED'
    },
    {
      ...source,
      id: 'pending',
      unitId: '101',
      date: '2026-11-19',
      status: 'PENDING'
    },
    {
      ...source,
      id: 'linked',
      unitId: '101',
      date: '2026-11-18',
      status: 'LINKED'
    },
    {
      ...source,
      id: 'future',
      unitId: '101',
      date: '2026-12-01',
      status: 'CONFIRMED'
    },
    {
      ...source,
      id: 'other',
      unitId: '202',
      date: '2026-11-30',
      status: 'CONFIRMED'
    }
  ];
  const before = structuredClone(ledger);
  const data = {
    ledger,
    propertyName: '모아빌라',
    unitId: '101',
    month: '2026-11',
    year: '2026'
  };
  const report = getReceiptReportDocument(data);
  expect(report.rows.map((row) => row[0])).toEqual(['2026-11-30', '2026-11-02']);
  expect(report.total).toEqual(['합계', '2건', BigInt('9007199254741000'), '']);
  expect(getReceiptReportDocument({
    ...data,
    query: '2026-11-02 9'
  }).total).toEqual(['합계', '1건', BigInt(9), '']);
  expect(getReceiptReportDocument({
    ...data,
    query: '9,007,199,254,740,991'
  }).rows).toHaveLength(1);
  expect(getReceiptReportDocument({
    ...data,
    query: '없는입금자'
  }).rows).toHaveLength(0);

  expect(getReceiptReportDocument({
    ...data,
    year: 'ALL'
  }).rows).toHaveLength(3);
  expect(getReceiptReportDocument({
    ...data,
    year: '2024'
  }).total).toEqual(['합계', '0건', BigInt(0), '']);
  expect(getReceiptReportDocument({
    ...data,
    unitId: 'missing'
  }).rows).toHaveLength(0);
  expect(ledger).toEqual(before);
});

test('선입금 환급은 원입금 합계를 보존하고 원입금 월의 선입금과 다음 달 충당 가능액에서 제외', () => {
  const ledger = {
    asOf: '2026-11-30',
    accounts: [],
    history: [],
    units: [{
      id: 'unit',
      label: '101호',
      status: 'ACTIVE' as const
    }],
    charges: [
      {
        id: 'oct',
        unitId: 'unit',
        month: '2026-10',
        amount: '50000',
        status: 'ISSUED' as const
      },
      {
        id: 'nov',
        unitId: 'unit',
        month: '2026-11',
        amount: '50000',
        status: 'ISSUED' as const
      }
    ],
    payments: [{
      id: 'payment',
      unitId: 'unit',
      accountId: 'account',
      date: '2026-10-13',
      payer: '주민',
      amount: '100000',
      status: 'CONFIRMED' as const,
      source: 'BANK_IMPORT' as const,
      reason: '',
      allocations: [{
        chargeId: 'oct',
        amount: '50000'
      }]
    }],
    refunds: [{
      id: 'refund',
      paymentId: 'payment',
      unitId: 'unit',
      accountId: 'account',
      buildingId: null,
      bankTransactionId: 'outgoing',
      date: '2026-11-01',
      amount: '50000',
      status: 'ACTIVE' as const
    }]
  };
  expect(getMonthlyPreviewIncome(ledger, '2026-10').household).toBe(BigInt(100000));
  expect(getMonthlyPreviewRows(ledger, '2026-10')[0]).toMatchObject({
    status: '납부완료',
    prepaid: BigInt(0)
  });
  expect(getMonthlyPreviewRows(ledger, '2026-11')[0].balance).toBe(BigInt(50000));
  expect(getMonthlyPreviewRows(ledger, '2026-11')[0].prepaid).toBe(BigInt(0));
  expect(getCumulativePreviewBalance(ledger, 'unit')).toMatchObject({
    received: BigInt(100000),
    refunded: BigInt(50000),
    balance: BigInt(50000)
  });
});

test('다음 달에 5만원 완납 입금을 부분·전액 환급하면 지난달도 미납을 반영하고 취소하면 복구', () => {
  const ledger = {
    asOf: '2026-11-30',
    accounts: [],
    history: [],
    units: [{
      id: 'unit',
      label: '103동 201호',
      status: 'ACTIVE' as const
    }],
    charges: [
      {
        id: 'charge',
        unitId: 'unit',
        month: '2026-10',
        amount: '50000',
        status: 'ISSUED' as const
      },
      {
        id: 'next-charge',
        unitId: 'unit',
        month: '2026-11',
        amount: '50000',
        status: 'ISSUED' as const
      }
    ],
    payments: [{
      id: 'payment',
      unitId: 'unit',
      accountId: 'account',
      date: '2026-10-13',
      payer: '주민',
      amount: '50000',
      status: 'CONFIRMED' as const,
      source: 'BANK_IMPORT' as const,
      reason: '',
      allocations: [{
        chargeId: 'charge',
        amount: '50000'
      }]
    }]
  };
  const refund = {
    id: 'refund',
    paymentId: 'payment',
    unitId: 'unit',
    accountId: 'account',
    buildingId: null,
    bankTransactionId: 'outgoing',
    date: '2026-11-15',
    amount: '20000',
    status: 'ACTIVE' as const
  };
  expect(getMonthlyPreviewRows(ledger, '2026-10')[0]).toMatchObject({
    status: '납부완료',
    applied: BigInt(50000),
    balance: BigInt(0),
    prepaid: BigInt(0)
  });
  expect(getReceiptRefundBalance(ledger, 'payment').available).toBe(BigInt(50000));
  expect(getReceiptRefundBalance({
    ...ledger,
    refunds: [refund]
  }, 'payment').available).toBe(BigInt(30000));
  expect(getMonthlyPreviewRows({
    ...ledger,
    refunds: [refund]
  }, '2026-10')[0]).toMatchObject({
    status: '일부납부',
    applied: BigInt(30000),
    balance: BigInt(20000),
    prepaid: BigInt(0)
  });
  const report = getReceiptReportDocument({
    propertyName: '모아빌라',
    ledger: {
      ...ledger,
      refunds: [refund]
    },
    month: '2026-10',
    unitId: 'unit',
    year: 'ALL'
  });
  expect(report.rows[0]).toEqual(['2026-10-13', '주민', BigInt(50000), '확정']);
  const fullyRefunded = {
    ...ledger,
    refunds: [{
      ...refund,
      amount: '50000'
    }]
  };
  expect(getConfirmedUnitReceipts(fullyRefunded, 'unit', '2026-10')).toHaveLength(0);
  const refundedReport = getReceiptReportDocument({
    propertyName: '모아빌라',
    ledger: fullyRefunded,
    month: '2026-10',
    unitId: 'unit',
    year: 'ALL'
  });
  expect(refundedReport.rows).toHaveLength(0);
  expect(refundedReport.total).toEqual(['합계', '0건', BigInt(0), '']);
  expect(getConfirmedUnitReceipts({
    ...fullyRefunded,
    refunds: fullyRefunded.refunds.map((item) => ({
      ...item,
      status: 'CANCELED' as const
    }))
  }, 'unit', '2026-10')).toHaveLength(1);
  expect(fullyRefunded.payments[0].amount).toBe('50000');
  expect(getMonthlyPreviewRows(fullyRefunded, '2026-10')[0]).toMatchObject({
    status: '미납',
    applied: BigInt(0),
    balance: BigInt(50000),
    prepaid: BigInt(0)
  });
  expect(getMonthlyPreviewRows(fullyRefunded, '2026-11')[0]).toMatchObject({
    status: '미납',
    carry: BigInt(50000),
    applied: BigInt(0),
    balance: BigInt(100000)
  });
  expect(getMonthlyPreviewIncome(fullyRefunded, '2026-10').household).toBe(BigInt(50000));
  expect(getMonthlyPreviewRows({
    ...ledger,
    refunds: [{
      ...refund,
      status: 'CANCELED'
    }]
  }, '2026-10')[0]).toMatchObject({
    status: '납부완료',
    applied: BigInt(50000),
    balance: BigInt(0)
  });
});
