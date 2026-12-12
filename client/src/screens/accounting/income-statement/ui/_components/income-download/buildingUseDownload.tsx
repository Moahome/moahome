'use client';

import { useQuery } from '@tanstack/react-query';
import {
  useCallback,
  useMemo
} from 'react';
import { useSession } from '@/entities/session';
import { createReportWorkbook } from '@/shared/lib/excel-report';
import { getCurrentMonth } from '@/shared/lib/month-range';
import { ReportDownload } from '@/shared/ui/report-download';
import { getCurrentBuildingBalance } from '../../../api/incomeStatementApi';
import { getBuildingUseReportDocuments } from '../../../model/buildingUseReport';
import { createBuildingUseReportPdf } from '../../../model/buildingUseReportPdf';
import type {
  IncomeStatementReport,
  IncomeStatementSource
} from '../../../model/incomeStatementTypes';

/** 선택한 동의 기간 손익과 다운로드를 열 때 확인한 현재 잔고를 모든 파일 형식에 적용합니다. */
export function BuildingUseDownload({
  propertyId,
  buildingId,
  report,
  source,
  presentation,
  onClose
}: {
  propertyId: string;
  buildingId: string;
  report: IncomeStatementReport;
  source: IncomeStatementSource;
  presentation: 'modal' | 'page';
  onClose: () => void;
}) {
  const session = useSession();
  const balance = useQuery({
    queryKey: ['income-download-building-balance', session.data?.id, propertyId, buildingId],
    queryFn: ({
      signal
    }) => getCurrentBuildingBalance(propertyId, buildingId, signal),
    enabled: Boolean(session.data),
    staleTime: Infinity,
    gcTime: 0,
    retry: false
  });
  const currentMonth = balance.data?.asOf.slice(0, 7) ?? getCurrentMonth();
  const documents = useMemo(() => getBuildingUseReportDocuments(report, source, buildingId, balance.data, currentMonth), [report, source, buildingId, balance.data, currentMonth]);
  const [period, ...additionalSheets] = documents;
  const createWorkbook = useCallback(() => createReportWorkbook({
    ...documents[0],
    additionalSheets: documents.slice(1)
  }), [documents]);
  const createPdf = useCallback(() => createBuildingUseReportPdf(documents, currentMonth), [documents, currentMonth]);

  return (
    <ReportDownload
      presentation={presentation}
      title={period.title}
      filename={`${report.propertyName}_${report.buildingName}_관리비 사용내역서_${report.range.startMonth}_${report.range.endMonth}`.replace(/[\\/:*?"<>|]/g, '_')}
      sourceKey={`${propertyId}:${buildingId}:${report.range.startMonth}:${report.range.endMonth}:${balance.data?.asOf}:${balance.data?.amount}`}
      documents={documents}
      formats={['pdf', 'excel', 'image']}
      excelDescription={additionalSheets.map((sheet) => sheet.title).join(' · ') || undefined}
      scopeLabel={period.description}
      pending={balance.isFetching}
      createWorkbook={createWorkbook}
      createPdf={createPdf}
      onClose={onClose}
    />
  );
}
