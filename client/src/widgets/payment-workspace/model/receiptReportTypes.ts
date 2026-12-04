import type { PreviewLedger } from './paymentPreviewTypes';

/** 다운로드를 연 시점의 원장과 세대·연도·검색 조건을 Excel·PDF·이미지에서 공유합니다. */
export interface ReceiptReportSnapshot {
  propertyName: string;
  ledger: PreviewLedger;
  month: string;
  unitId: string;
  year: string;
  query?: string;
}
