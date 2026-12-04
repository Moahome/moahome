import dynamic from 'next/dynamic';
import {
  usePathname,
  useSearchParams
} from 'next/navigation';
import { useSession } from '@/entities/session';
import { useManagementContext } from '@/features/enter-service';
import { useReportDownload } from '@/shared/ui/report-download';
import { usePaymentWorkspace } from '../../payment-workspace-provider/paymentWorkspaceProvider';

const ReceiptDownload = dynamic(() => import('../../_components/receipt-download/receiptDownload').then((module) => module.ReceiptDownload), {
  ssr: false
});

/** 현재 권한의 관리대상 이름과 페이지로 나누기 전 원장을 고정해 다운로드를 엽니다. */
export function useMonthlyReceiptsDownload(month: string, unitId: string, year: string, query: string) {
  const {
    ledger, propertyId, busy
  } = usePaymentWorkspace();
  const session = useSession();
  const context = useManagementContext(session.data?.id, propertyId, false);
  const {
    openDownload
  } = useReportDownload();
  const pathname = usePathname();
  const search = useSearchParams();
  const disabled = busy || !context.data?.name || !ledger.units.some((unit) => unit.id === unitId);

  /** 다운로드 진입 때만 복제해 이후 원장 갱신이 열린 파일의 내용을 바꾸지 않게 합니다. */
  function download() {
    if (disabled || !context.data?.name)
      return;
    const data = {
      propertyName: context.data.name,
      ledger: structuredClone(ledger),
      month,
      unitId,
      year,
      query
    };
    const params = new URLSearchParams(search);
    params.set('year', year);
    if (query)
      params.set('q', query);
    else
      params.delete('q');
    openDownload({
      pageHref: `${pathname}/download?${params}`,
      render: (presentation, onClose) => (
        <ReceiptDownload
          data={data}
          presentation={presentation}
          onClose={onClose}
        />
      )
    });
  }

  return {
    download,
    disabled
  };
}
