'use client';

import {
  PageCancelButton,
  ModalCloseButton,
  ClientModal
} from '@/shared/ui/client-modal';
import { getBankAccountLabel } from '@/entities/banking';
import { formatWon } from '@/shared/lib/format';
import { Button } from '@/shared/ui/button';
import { DataTable } from '@/shared/ui/data-table';
import { FileDropzone } from '@/shared/ui/file-dropzone';
import { ListHeader } from '@/shared/ui/list-header';
import {
  getDateRangeQuery,
  getMonthDateRange
} from '@/shared/lib/date-range';
import { Pagination } from '@/shared/ui/pagination';
import { Toast } from '@/shared/ui/toast';
import {
  useRouter,
  useSearchParams
} from 'next/navigation';
import {
  useRef,
  useState
} from 'react';
import {
  paymentError,
  previewBankFile
} from '../../api/paymentApi';
import type { PreviewPayment } from '../../model/paymentPreviewTypes';
import { PaymentDetail } from '../_components/payment-detail/paymentDetail';
import { ManualPayment } from '../manual-payment/manualPayment';
import { usePaymentWorkspace } from '../payment-workspace-provider/paymentWorkspaceProvider';
import { MonthlyCollectionWorkspace } from './_components/monthly-collection-workspace/monthlyCollectionWorkspace';
import { PaymentMatchingList } from './_components/payment-matching-list/paymentMatchingList';
import { IMPORT_PAGE_SIZE } from './_constants/paymentWorkspace';
import { usePaymentMatchingList } from './_hooks/usePaymentMatchingList';
import styles from './paymentWorkspace.module.css';

/** 통장 관리와 입금 관리의 진입 경로에서 각 조회 화면을 조합합니다. */
export function PaymentWorkspace({
  propertyId,
  view,
  banking = false
}: {
  propertyId: string;
  view: 'matching' | 'monthly';
  banking?: boolean;
}) {
  return (
    <section
      className={styles.page}
      aria-labelledby={'payment-title'}
    >
      {view === 'monthly' ? (
        <MonthlyCollectionWorkspace
          propertyId={propertyId}
          banking={banking}
          headerClassName={styles['monthly-header']}
        />
      ) : (
        <PaymentMatchingWorkspace
          propertyId={propertyId}
          banking={banking}
        />
      )}
    </section>
  );
}

/** 입금 목록, 상세, 수동 등록과 은행 파일 가져오기를 연결합니다. */
function PaymentMatchingWorkspace({
  propertyId,
  banking
}: {
  propertyId: string;
  banking: boolean;
}) {
  const router = useRouter();
  const searchParams = useSearchParams();
  const {
    ledger,
    update,
    busy
  } = usePaymentWorkspace();
  const list = usePaymentMatchingList(propertyId);
  const {
    selected,
    tab,
    setDateRange,
    setSelection,
    setTab,
    setQuery,
    setPage,
    setBuilding
  } = list;
  const [detailId, setDetailId] = useState<string | null>(null);
  const [manualOpen, setManualOpen] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const [prepared, setPrepared] = useState<PreviewPayment[]>([]);
  const [importPage, setImportPage] = useState(1);
  const [excludedImportIds, setExcludedImportIds] = useState<string[]>([]);
  const [reading, setReading] = useState(false);
  const readingRef = useRef(false);
  const [filename, setFilename] = useState('');
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [duplicateCount, setDuplicateCount] = useState(0);
  const [error, setError] = useState('');
  const [errorVersion, setErrorVersion] = useState(0);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const excludedImports = new Set(excludedImportIds);
  const selectedImport = prepared.filter((payment) => !excludedImports.has(payment.id));
  const importPageCount = Math.max(1, Math.ceil(prepared.length / IMPORT_PAGE_SIZE));
  const currentImportPage = Math.min(importPage, importPageCount);
  const visibleImport = prepared.slice((currentImportPage - 1) * IMPORT_PAGE_SIZE, currentImportPage * IMPORT_PAGE_SIZE);
  const selectedOnImportPage = visibleImport.filter((payment) => !excludedImports.has(payment.id));

  /** 가져오기나 등록 후 실제 입금일이 속한 달로 목록을 이동합니다. */
  function setMonth(value: string) {
    setDateRange(getMonthDateRange(value));
  }

  function showError(message: string) {
    setError(message);
    setErrorVersion((version) => version + 1);
  }

  /** 페이지 밖의 선택을 유지하며 체크 해제한 입금은 이번 가져오기에서만 제외합니다. */
  function toggleImport(payment: PreviewPayment) {
    setExcludedImportIds((current) => current.includes(payment.id) ? current.filter((id) => id !== payment.id) : [...current, payment.id]);
  }

  /** 서버에서 선택 전체를 검증·삭제한 결과만 반영하고 실패하면 체크와 확인창을 유지합니다. */
  async function deleteSelected() {
    if (!selected.length)
      return;
    const failure = await update({
      type: 'delete-many',
      data: {
        paymentIds: selected.map((payment) => payment.id)
      }
    }, '선택한 입금을 삭제했어요.');
    if (failure) {
      showError(failure);

      return;
    }
    setDeleteOpen(false);
    setSelection(null);
    setPage(1);
  }

  const detail = ledger.payments.find((payment) => payment.id === detailId);

  /** PC는 목록을 유지한 중앙 모달, 모바일은 기존 관리 화면과 같은 독립 상세 주소를 사용합니다. */
  function openPayment(id: string) {
    if (window.matchMedia('(max-width: 767px)').matches) {
      const period = getDateRangeQuery(searchParams);
      router.push(`/manage/${propertyId}/payments/matching/${encodeURIComponent(id)}${period.size ? `?${period}` : ''}`);

      return;
    }
    setDetailId(id);
  }

  function processed(id: string, status: PreviewPayment['status'], receiptType?: PreviewPayment['receiptType']) {
    setDetailId(id);
    setTab(status === 'CONFIRMED' && receiptType === 'OTHER' ? 'OTHER' : status);
    setPage(1);
  }

  /** 은행 파일 원본을 서버에서 검증·미리보기하며 가져오기 전에는 거래나 수납 원장을 변경하지 않습니다. */
  async function readFile(file?: File) {
    if (!file || readingRef.current)
      return;
    readingRef.current = true;
    setPrepared([]);
    setExcludedImportIds([]);
    setImportPage(1);
    setDuplicateCount(0);
    setFilename(file.name);
    setSelectedFile(file);
    setReading(true);
    try {
      const result = await previewBankFile(propertyId, file);
      setPrepared(result.rows);
      setDuplicateCount(result.duplicateCount);
    } catch (failure) {
      showError(paymentError(failure));
    } finally {
      readingRef.current = false;
      setReading(false);
    }
  }

  async function commitImport() {
    if (!selectedFile || !selectedImport.length)
      return;
    const previousIds = new Set(ledger.payments.map((payment) => payment.id));
    const failure = await update({
      type: 'import',
      file: selectedFile,
      transactionIds: selectedImport.map((payment) => payment.id)
    }, '거래를 가져왔어요. 일치 입금은 처리 완료에서, 나머지는 확인 필요에서 확인해주세요.', (saved) => {
      const imported = saved.payments.filter((payment) => !previousIds.has(payment.id));
      const target = imported.find((payment) => payment.status === 'PENDING') ?? imported.find((payment) => payment.status === 'CONFIRMED');
      if (!target)
        return;
      setMonth(target.date.slice(0, 7));
      setTab(target.status);
    });
    if (failure) {
      showError(failure);

      return;
    }
    setPage(1);
    setSelection(null);
    setQuery('');
    setBuilding('');
    setImportOpen(false);
    setPrepared([]);
    setSelectedFile(null);
  }

  return (
    <>
      <ListHeader
        className={styles.header}
        actionsClassName={styles['header-actions']}
        menu={banking ? '통장 관리' : '입금 관리'}
        title={'입금 확인·매칭'}
        titleId={'payment-title'}
        description={'명단과 일치하는 입금은 자동 확정하고 세대별로 누적합니다.'}
        actions={(
          <>
            {ledger.payments.some((payment) => payment.source === 'BANK_IMPORT' && payment.status === 'PENDING' && payment.unitId) && (
              <Button
                variant={'outline'}
                loading={busy}
                onClick={async () => {
                  const failure = await update({
                    type: 'confirm-matches'
                  }, '명단과 일치하는 입금을 누적 수납으로 확정했어요.');
                  if (failure) {
                    showError(failure);

                    return;
                  }
                  setSelection(null);
                  setTab('CONFIRMED');
                }}
              >
                일치 입금 자동 확정
              </Button>
            )}
            <Button
              onClick={() => setManualOpen(true)}
            >
              ＋ 수동 입금 등록
            </Button>
            <Button
              variant={'outline'}
              onClick={() => {
                setPrepared([]);
                setExcludedImportIds([]);
                setImportPage(1);
                setDuplicateCount(0);
                setSelectedFile(null);
                setFilename('');
                setImportOpen(true);
              }}
            >
              통장 내역 가져오기
            </Button>
          </>
        )}
      />
      <p
        className={styles.notice}
      >
        {tab === 'OTHER' ? '세대 외 입금을 항목별로 관리합니다. 세대 관리비 납부액과 선입금에는 포함되지 않습니다.' : '명단의 이름·세대와 일치하는 입금은 자동 확정하며, 세대별 누적 입금액과 선입금을 관리합니다.'}
      </p>
      <PaymentMatchingList
        list={list}
        busy={busy}
        onOpenPayment={openPayment}
        onDelete={() => setDeleteOpen(true)}
      />
      {detail && (
        <PaymentDetail
          key={detail.id}
          paymentId={detail.id}
          onClose={() => setDetailId(null)}
          onProcessed={processed}
        />
      )}
      {manualOpen && (
        <ManualPayment
          onClose={() => setManualOpen(false)}
          onCreated={(id, date, transferAccountId) => {
            if (transferAccountId) {
              setManualOpen(false);
              const query = new URLSearchParams({
                month: date.slice(0, 7),
                account: transferAccountId,
                registered: 'transfer'
              });
              router.push(`/manage/${propertyId}/banking/transactions?${query}`);

              return;
            }
            setManualOpen(false);
            setSelection(null);
            setTab('PENDING');
            setMonth(date.slice(0, 7));
            setQuery('');
            setPage(1);
            openPayment(id);
          }}
        />
      )}
      {importOpen && (
        <ClientModal
          className={styles['import-modal']}
          onClose={() => {
            if (!reading && !busy)
              setImportOpen(false);
          }}
          busy={reading || busy}
          aria-labelledby={'payment-import-title'}
        >
          <div
            className={styles['modal-header']}
          >
            <h2
              id={'payment-import-title'}
            >
              통장 내역 가져오기
            </h2>
            <ModalCloseButton
              aria-label={'통장 내역 가져오기 닫기'}
              disabled={reading || busy}
              onClick={() => setImportOpen(false)}
            />
          </div>
          <p>
            이름 또는 세대 표기가 한 세대와 일치하는 입금은 가져올 때 자동 확정합니다. 나머지만 세대를 확인해주세요.
          </p>
          <p>
            관리계좌:
            {getBankAccountLabel(ledger.accounts[0])}
          </p>
          <FileDropzone
            label={'통장 거래내역 업로드 영역'}
            inputLabel={'거래내역 파일'}
            accept={'.xls,.xlsx,.csv'}
            description={'.xls · .xlsx · .csv · 최대 5MB · 5,000행'}
            busy={reading || busy}
            onFile={(file) => {
              void readFile(file);
            }}
          />
          {filename && (
            <p
              className={styles.filename}
            >
              {filename}
            </p>
          )}
          <p>
            은행에서 내려받은 거래내역 파일을 그대로 올려주세요. 거래 머리글을 자동으로 찾고 입금 내역만 가져옵니다. 입금자명 열이 없는 입출금 양식은 적요를 사용합니다.
          </p>
          {prepared.length > 0 && (
            <>
              <div
                className={styles['selection-bar']}
              >
                <span
                  role={'status'}
                >
                  {`선택 ${selectedImport.length}건 · 제외 ${prepared.length - selectedImport.length}건`}
                </span>
                <div
                  className={styles.actions}
                >
                  <Button
                    variant={'text'}
                    size={'sm'}
                    disabled={reading || busy}
                    onClick={() => setExcludedImportIds([])}
                  >
                    전체 선택
                  </Button>
                  <Button
                    variant={'text'}
                    size={'sm'}
                    disabled={reading || busy}
                    onClick={() => setExcludedImportIds(prepared.map((payment) => payment.id))}
                  >
                    전체 해제
                  </Button>
                </div>
              </div>
              <DataTable
                label={'은행 거래 미리보기'}
                rows={visibleImport}
                getRowKey={(payment) => payment.id}
                minWidth={420}
                emptyState={''}
                columns={[
                  {
                    key: 'selection',
                    width: 44,
                    header: (
                      <input
                        type={'checkbox'}
                        aria-label={'미리보기 현재 페이지 전체 선택'}
                        checked={visibleImport.length > 0 && selectedOnImportPage.length === visibleImport.length}
                        ref={(element) => {
                          if (element)
                            element.indeterminate = selectedOnImportPage.length > 0 && selectedOnImportPage.length < visibleImport.length;
                        }}
                        disabled={reading || busy}
                        onChange={(event) => {
                          const pageIds = new Set(visibleImport.map((payment) => payment.id));
                          setExcludedImportIds((current) => event.target.checked ? current.filter((id) => !pageIds.has(id)) : [...new Set([...current, ...pageIds])]);
                        }}
                      />
                    ),
                    render: (payment) => (
                      <input
                        type={'checkbox'}
                        aria-label={`${payment.date} ${payment.payer} ${formatWon(payment.amount)} 가져오기 선택`}
                        checked={!excludedImports.has(payment.id)}
                        disabled={reading || busy}
                        onChange={() => toggleImport(payment)}
                      />
                    )
                  },
                  {
                    key: 'date',
                    header: '입금일',
                    render: (payment) => payment.date
                  },
                  {
                    key: 'payer',
                    header: '입금자명',
                    rowHeader: true,
                    render: (payment) => payment.payer
                  },
                  {
                    key: 'amount',
                    header: '금액',
                    align: 'right',
                    render: (payment) => formatWon(payment.amount)
                  }
                ]}
              />
              <Pagination
                label={'은행 미리보기 페이지'}
                unit={'건'}
                total={prepared.length}
                page={currentImportPage}
                pageCount={importPageCount}
                pageSize={IMPORT_PAGE_SIZE}
                onPageChange={setImportPage}
              />
              <p
                className={styles.notice}
              >
                10건씩 표시합니다. 체크를 해제한 입금은 이번 가져오기에서 제외하며, 다음 업로드 때 다시 선택할 수 있습니다.
              </p>
            </>
          )}
          <p>
            {reading ? '파일을 확인하고 있습니다.' : `가져오기 후보 ${prepared.length}건 · ${duplicateCount}건 중복 제외 · 거래번호 또는 날짜·입금자·금액을 기준으로 검사합니다.`}
          </p>
          <div
            className={styles.actions}
          >
            <PageCancelButton
              variant={'outline'}
              disabled={reading || busy}
              onClick={() => setImportOpen(false)}
            >
              취소
            </PageCancelButton>
            <Button
              loading={busy}
              disabled={reading || !selectedImport.length}
              onClick={commitImport}
            >
              {selectedImport.length ? `선택한 ${selectedImport.length}건 가져오기` : '입금 거래 가져오기'}
            </Button>
          </div>
        </ClientModal>
      )}
      {deleteOpen && (
        <ClientModal
          className={styles['import-modal']}
          onClose={() => setDeleteOpen(false)}
          busy={busy}
          aria-labelledby={'payment-delete-title'}
        >
          <div
            className={styles['modal-header']}
          >
            <h2
              id={'payment-delete-title'}
            >
              선택한 입금을 삭제할까요?
            </h2>
            <ModalCloseButton
              aria-label={'선택 삭제 확인 닫기'}
              disabled={busy}
              onClick={() => setDeleteOpen(false)}
            />
          </div>
          <p>
            선택한 입금
            {selected.length}
            건을 삭제합니다. 같은 엑셀 파일로 다시 가져올 수 있습니다.
          </p>
          <ul>
            {selected.map((payment) => (
              <li
                key={payment.id}
              >
                {payment.date}
                {' '}
                ·
                {' '}
                {payment.payer}
                {' '}
                ·
                {' '}
                {formatWon(payment.amount)}
              </li>
            ))}
          </ul>
          <div
            className={styles.actions}
          >
            <PageCancelButton
              variant={'outline'}
              disabled={busy}
              onClick={() => setDeleteOpen(false)}
            >
              취소
            </PageCancelButton>
            <Button
              variant={'outline'}
              tone={'danger'}
              loading={busy}
              onClick={deleteSelected}
            >
              삭제
            </Button>
          </div>
        </ClientModal>
      )}
      {error && (
        <Toast
          key={errorVersion}
          message={error}
          tone={'error'}
          onClose={() => setError('')}
        />
      )}
    </>
  );
}
