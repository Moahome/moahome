'use client';

import {
  useCallback,
  useMemo
} from 'react';
import { ReportDownload } from '@/shared/ui/report-download';
import {
  createReceiptWorkbook,
  getReceiptReportDocument
} from '../../../model/receiptReport';
import type { ReceiptReportSnapshot } from '../../../model/receiptReportTypes';

/** 선택한 세대·연도의 고정 자료를 공통 Excel·PDF·PNG 미리보기와 저장에 전달합니다. */
export function ReceiptDownload({
  data, presentation, onClose
}: {
  data: ReceiptReportSnapshot;
  presentation: 'modal' | 'page';
  onClose: () => void;
}) {
  const document = useMemo(() => getReceiptReportDocument(data), [data]);
  const createWorkbook = useCallback(() => createReceiptWorkbook(data), [data]);
  const createPdf = useCallback(() => import('../../../model/receiptReportPdf').then((module) => module.createReceiptReportPdf(data)), [data]);
  const unitLabel = data.ledger.units.find((unit) => unit.id === data.unitId)?.label ?? '';
  const yearLabel = data.year === 'ALL' ? '전체연도' : data.year;
  const filename = `${data.propertyName}_${unitLabel}_입금내역_${data.month}_${yearLabel}`.replace(/[\\/:*?"<>|]/g, '_');

  return (
    <ReportDownload
      presentation={presentation}
      title={'전체 입금 내역 다운로드'}
      description={document.description}
      filename={filename}
      excelDescription={'XLSX 파일'}
      pdfDescription={'A4 세로'}
      sourceKey={JSON.stringify([filename, data.query ?? ''])}
      documents={[document]}
      highlights={[{
        label: '입금 건수',
        value: document.total![1]
      }, {
        label: '입금 합계',
        value: document.total![2],
        tone: 'primary'
      }]}
      scopeLabel={`${unitLabel} · ${data.year === 'ALL' ? '전체 연도' : `${data.year}년`} · ${document.rows.length}건${data.query?.trim() ? ` · 검색: ${data.query.trim()}` : ''}`}
      createWorkbook={createWorkbook}
      createPdf={createPdf}
      onClose={onClose}
    />
  );
}
