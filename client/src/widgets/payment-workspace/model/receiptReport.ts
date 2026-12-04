import type { ReportDefinition } from '@/shared/lib/excel-report';
import {
  filterUnitReceipts,
  getConfirmedUnitReceipts
} from './paymentPreview';
import type { ReceiptReportSnapshot } from './receiptReportTypes';

/** 화면과 같은 유효 입금을 연도·검색어로 좁히고 페이지 구분 없이 실제 입금 전액을 합산합니다. */
export function getReceiptReportDocument(data: ReceiptReportSnapshot): ReportDefinition {
  const unit = data.ledger.units.find((item) => item.id === data.unitId);
  const receipts = unit ? filterUnitReceipts(getConfirmedUnitReceipts(data.ledger, data.unitId, data.month), data.year, data.query) : [];
  const total = receipts.reduce((sum, payment) => sum + BigInt(payment.amount), BigInt(0));

  return {
    title: `${data.propertyName} 전체 입금 내역`,
    description: `${unit?.label ?? '세대 없음'} · ${data.month} 말 기준 · ${data.year === 'ALL' ? '전체 연도' : `${data.year}년`}${data.query?.trim() ? ` · 검색: ${data.query.trim()}` : ''}`,
    sheet: '전체 입금 내역',
    summary: [{
      label: '검색어',
      value: data.query?.trim() || '전체'
    }, {
      label: '세대',
      value: unit?.label ?? '세대 없음'
    }, {
      label: '조회 기준',
      value: `${data.month} 말`
    }, {
      label: '입금 연도',
      value: data.year === 'ALL' ? '전체 연도' : `${data.year}년`
    }, {
      label: '입금 건수',
      value: `${receipts.length}건`
    }],
    columns: [{
      label: '입금일',
      width: 34
    }, {
      label: '입금자',
      width: 76
    }, {
      label: '입금액',
      width: 48,
      align: 'right'
    }, {
      label: '상태',
      width: 26,
      align: 'center'
    }],
    rows: receipts.map((payment) => [payment.date, payment.payer, BigInt(payment.amount), '확정']),
    total: ['합계', `${receipts.length}건`, total, ''],
    note: '조회월 말까지의 확정 입금을 최신순으로 표시합니다. 취소·미확정 입금은 제외하며, 입금액은 청구 충당액과 다를 수 있습니다.'
  };
}


/** PDF·이미지와 같은 전체 입금 문서를 공통 Excel 서식으로 저장합니다. */
export async function createReceiptWorkbook(data: ReceiptReportSnapshot): Promise<Blob> {
  const {
    createReportWorkbook
  } = await import('@/shared/lib/excel-report');

  return createReportWorkbook(getReceiptReportDocument(data));
}
