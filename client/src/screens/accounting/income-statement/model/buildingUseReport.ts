import type { ReportDefinition } from '@/shared/lib/excel-report';
import { formatMonthRange } from '@/shared/lib/month-range';
import { getIncomeStatement } from './incomeStatement';
import type {
  BuildingUseReportDocuments,
  IncomeRecord,
  IncomeStatementReport,
  IncomeStatementRow,
  IncomeStatementSource
} from './incomeStatementTypes';

const REPORT_COLUMNS = [{
  label: '항목',
  width: 38
}, {
  label: '금액',
  width: 23,
  align: 'right'
}] as const;

/** 기간과 월별 금액은 같은 손익 집계를 사용하고, 현재 보유금은 내려받는 날의 자료로 표시합니다. */
export function getBuildingUseReportDocuments(
  report: IncomeStatementReport,
  source: IncomeStatementSource,
  buildingId: string,
  balance: {
    asOf: string;
    amount: bigint | null;
  } | undefined,
  currentMonth: string
): BuildingUseReportDocuments {
  const description = `${report.propertyName} ${report.buildingName} · ${formatMonthRange(report.range)}`;
  const base = {
    description,
    highlightNegative: true,
    note: report.issues.length
      ? `등록 자료 기준 · 미반영 ${report.issues.length}건 · 손익 미확정`
      : '등록된 부과·확인된 지출 기준 · 손익 미확정'
  };
  const monthlyRecords = new Map<string, IncomeRecord[]>();
  for (const record of source.records) {
    const records = monthlyRecords.get(record.month);
    if (records)
      records.push(record);
    else
      monthlyRecords.set(record.month, [record]);
  }
  const byMonth = report.monthly.map(({
    month
  }) => {
    const monthly = getIncomeStatement({
      ...source,
      issues: [],
      records: monthlyRecords.get(month) ?? []
    }, {
      startMonth: month,
      endMonth: month
    }, buildingId)!;

    return {
      month: formatMonthRange(monthly.range),
      amounts: new Map(monthly.rows.map((row) => [row.id, row.amount]))
    };
  });
  const balanceBasis = balance ? ` · ${balance.asOf} 기준` : '';
  const accounts = report.rows.filter((row) => row.kind === 'account');
  const revenueAccounts = accounts.filter((row) => row.id.startsWith('operatingRevenue:'));
  // 단일 관리비수입 과목과 같은 운영수익 소계는 한 줄로 표시합니다.
  const singleRevenue = revenueAccounts.length === 1 ? revenueAccounts[0] : undefined;
  const periodRows = report.rows.filter((row) => row.kind !== 'total' && row !== singleRevenue);
  const accountName = (row: IncomeStatementRow) => row.label.replace(/^\d{3}\s+/, '');
  const periodLabels = {
    'operating-revenue': singleRevenue ? accountName(singleRevenue) : '운영수익',
    'operating-expense': '운영비용',
    'operating-profit': '운영손익',
    'other-profit': '영업외손익',
    profit: '순손익'
  };
  const label = (row: IncomeStatementRow) => row.kind === 'account'
    ? `    ${accountName(row)}`
    : periodLabels[row.id as keyof typeof periodLabels] ?? row.label;
  const kind = (row: IncomeStatementRow) => row.kind === 'account' ? 'detail' as const : 'section' as const;

  const period: ReportDefinition = {
    ...base,
    title: '관리비 사용내역서',
    sheet: '기간 합계',
    columns: [REPORT_COLUMNS[0], {
      ...REPORT_COLUMNS[1],
      label: '기간 합계'
    }],
    rows: periodRows.map((row) => [label(row), row.amount]),
    rowKinds: periodRows.map(kind),
    total: ['기간 순손익', report.profit],
    summary: [{
      label: `현재 잔고${balanceBasis}`,
      value: balance ? balance.amount ?? '미설정' : '조회할 수 없음'
    }]
  };

  // 짧은 기간은 같은 항목의 월별 금액과 합계를 비교할 수 있도록 한 표에 표시합니다.
  if (byMonth.length <= 3) {
    const showPeriodTotal = byMonth.length > 1;
    const amountsFor = (id: string, amount: bigint) => [
      ...byMonth.map((month) => month.amounts.get(id) ?? BigInt(0)),
      ...(showPeriodTotal ? [amount] : [])
    ];
    const inProgress = report.monthly.some((entry) => entry.month === currentMonth);
    const note = inProgress ? `${period.note} · ${formatMonthRange({
      startMonth: currentMonth,
      endMonth: currentMonth
    })} 집계 진행 중` : period.note;

    return [{
      ...period,
      sheet: '관리비 사용내역서',
      columns: [
        REPORT_COLUMNS[0],
        ...byMonth.map((entry) => ({
          ...REPORT_COLUMNS[1],
          label: entry.month
        })),
        ...(showPeriodTotal ? [period.columns[1]] : [])
      ],
      rows: periodRows.map((row) => [label(row), ...amountsFor(row.id, row.amount)]),
      total: ['순손익', ...amountsFor('profit', report.profit)],
      note
    }];
  }

  const amountColumns = ['운영수익', '운영비용', '영업외손익', '순손익'].map((label) => ({
    label,
    width: 18,
    align: 'right' as const
  }));
  const monthColumn = {
    label: '월',
    width: 19
  };

  return [period, {
    ...base,
    title: '월별 요약',
    sheet: '월별 요약',
    columns: [monthColumn, ...amountColumns],
    rows: byMonth.map(({
      month, amounts
    }) => [month, ...['operating-revenue', 'operating-expense', 'other-profit', 'profit'].map((id) => amounts.get(id)!)]),
    summary: []
  }, {
    ...base,
    title: '월별 상세',
    sheet: '월별 상세',
    columns: [monthColumn, ...REPORT_COLUMNS],
    // 순손익은 항목 표시값을 더하지 않고 월별 요약과 같은 순손익을 가져옵니다.
    rows: byMonth.flatMap(({
      month, amounts
    }) => [
      ...accounts.map((row) => [month, accountName(row), amounts.get(row.id) ?? BigInt(0)]),
      [month, '월 순손익', amounts.get('profit')!]
    ]),
    rowKinds: byMonth.flatMap(() => [
      ...accounts.map((row) => row.id.startsWith('operatingRevenue:') ? 'section' as const : 'detail' as const),
      'total' as const
    ]),
    summary: []
  }];
}
