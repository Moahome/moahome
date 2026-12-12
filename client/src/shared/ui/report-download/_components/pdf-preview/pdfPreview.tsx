import {
  LoadingState,
  StateMessage
} from '@/shared/ui/state-message';
import {
  useEffect,
  useRef,
  useState
} from 'react';
import type { PDFDocumentProxy } from 'pdfjs-dist/legacy/build/pdf.mjs';
import { Button } from '@/shared/ui/button';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { ReportPreviewZoom } from '../report-preview-zoom/reportPreviewZoom';
import styles from './pdfPreview.module.css';

/** 다운로드할 PDF 자체를 읽어 모바일에서도 브라우저 내장 뷰어에 의존하지 않고 출력 페이지를 보여줍니다. */
export function PdfPreview({
  blob,
  fill = false,
  orientation = 'portrait'
}: { blob: Blob;
fill?: boolean;
orientation?: 'portrait' | 'landscape' }) {
  const [document, setDocument] = useState<PDFDocumentProxy | null>(null);
  const [error, setError] = useState(false);
  const [page, setPage] = useState(1);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    let active = true;
    let task: ReturnType<typeof import('pdfjs-dist/legacy/build/pdf.mjs')['getDocument']> | undefined;

    async function open() {
      try {
        // 최신 Map API가 없는 설치 앱에서도 표시하도록 본체와 Worker 모두 같은 버전의 호환 빌드를 사용합니다.
        const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs');
        pdfjs.GlobalWorkerOptions.workerSrc = new URL('pdfjs-dist/legacy/build/pdf.worker.min.mjs', import.meta.url).toString();
        const bytes = await blob.arrayBuffer();
        if (!active)
          return;
        task = pdfjs.getDocument({
          data: bytes
        });
        const result = await task.promise;
        if (active)
          setDocument(result);
      } catch {
        if (active)
          setError(true);
      }
    }

    void open();

    return () => {
      active = false;
      void task?.destroy();
    };
  }, [blob, retry]);
  if (error)
    return (
      <StateMessage
        variant={'review-required'}
        layout={'inline'}
        role={'alert'}
        title={'PDF 미리보기를 표시하지 못했어요'}
        description={'다시 시도하거나 PDF 파일을 내려받아 확인해주세요.'}
        actions={(
          <Button
            variant={'outline'}
            onClick={() => {
              setError(false);
              setRetry((value) => value + 1);
            }}
          >
            다시 시도
          </Button>
        )}
      />
    );
  if (!document)
    return (
      <LoadingState
        title={'PDF 미리보기를 불러오고 있어요.'}
      />
    );

  const pageLabel = `${orientation === 'landscape' ? 'A4 가로' : 'A4 세로'} · ${page} / ${document.numPages}페이지`;
  const pagePreview = (
    <PdfPage
      key={page}
      document={document}
      page={page}
      scale={fill ? 3 : 2}
    />
  );
  const navigation = (
    <div>
      <Button
        variant={'outline'}
        size={'sm'}
        iconOnly
        aria-label={'PDF 이전 페이지'}
        disabled={page === 1}
        onClick={() => setPage(page - 1)}
      >
        <ServiceIcon
          name={'chevron'}
          direction={'left'}
        />
      </Button>
      <Button
        variant={'outline'}
        size={'sm'}
        iconOnly
        aria-label={'PDF 다음 페이지'}
        disabled={page === document.numPages}
        onClick={() => setPage(page + 1)}
      >
        <ServiceIcon
          name={'chevron'}
        />
      </Button>
    </div>
  );

  return (
    <ReportPreviewZoom
      page={page}
      pageLabel={pageLabel}
      navigation={navigation}
      fill={fill}
      orientation={orientation}
    >
      {pagePreview}
    </ReportPreviewZoom>
  );
}

/** 페이지 전환·닫기 시 진행 중인 캔버스 작업을 취소해 이전 페이지가 새 화면을 덮어쓰지 않게 합니다. */
function PdfPage({
  document,
  page,
  scale
}: { document: PDFDocumentProxy;
page: number;
scale: number }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [ready, setReady] = useState(false);
  const [failed, setFailed] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    let active = true;
    let task: ReturnType<Awaited<ReturnType<PDFDocumentProxy['getPage']>>['render']> | undefined;
    void document.getPage(page).then(async (pdfPage) => {
      if (!active || !canvas.current)
        return;
      const viewport = pdfPage.getViewport({
        scale
      });
      canvas.current.width = Math.ceil(viewport.width);
      canvas.current.height = Math.ceil(viewport.height);
      task = pdfPage.render({
        canvas: canvas.current,
        viewport
      });
      await task.promise;
      if (active)
        setReady(true);
    }).catch(() => {
      if (active)
        setFailed(true);
    });

    return () => {
      active = false;
      task?.cancel();
    };
  }, [document, page, scale, retry]);

  return (
    <div
      className={styles.page}
    >
      {!ready && !failed && (
        <LoadingState
          layout={'inline'}
          title={'페이지를 그리고 있어요.'}
        />
      )}
      {failed && (
        <StateMessage
          variant={'review-required'}
          layout={'inline'}
          role={'alert'}
          title={'페이지를 표시하지 못했어요'}
          description={'같은 페이지를 다시 불러와주세요.'}
          actions={(
            <Button
              variant={'outline'}
              onClick={() => {
                setFailed(false);
                setRetry((value) => value + 1);
              }}
            >
              다시 시도
            </Button>
          )}
        />
      )}
      <canvas
        ref={canvas}
        role={'img'}
        aria-label={`PDF ${page}페이지 미리보기`}
        hidden={!ready}
      />
    </div>
  );
}
