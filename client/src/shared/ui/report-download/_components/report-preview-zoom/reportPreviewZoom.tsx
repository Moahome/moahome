import {
  useState,
  type ReactNode
} from 'react';
import { Button } from '@/shared/ui/button';
import styles from './reportPreviewZoom.module.css';

const A4_WIDTH = {
  portrait: 794,
  landscape: 1123
};
const ZOOM_STEP = 25;
const MIN_ZOOM = 50;
const MAX_ZOOM = 200;

/** 배율과 페이지 조작을 미리보기 밖에 두고 새 페이지는 같은 배율로 상단부터 보여줍니다. */
export function ReportPreviewZoom({
  page,
  pageLabel,
  navigation,
  children,
  description,
  fill = false,
  orientation = 'portrait'
}: {
  page: number;
  pageLabel: string;
  navigation: ReactNode;
  children: ReactNode;
  description?: ReactNode;
  fill?: boolean;
  orientation?: 'portrait' | 'landscape';
}) {
  const [zoom, setZoom] = useState(100);

  return (
    <div
      className={styles.preview}
      data-fill={fill || undefined}
    >
      <div
        className={styles['zoom-bar']}
      >
        {description}
        <div
          className={styles.controls}
          role={'group'}
          aria-label={'미리보기 배율'}
        >
          <Button
            variant={'outline'}
            size={'sm'}
            iconOnly
            aria-label={'축소'}
            disabled={zoom <= MIN_ZOOM}
            onClick={() => setZoom((current) => Math.max(MIN_ZOOM, current - ZOOM_STEP))}
          >
            −
          </Button>
          <span
            className={styles.scale}
            aria-live={'polite'}
          >
            {zoom}
            %
          </span>
          <Button
            variant={'outline'}
            size={'sm'}
            iconOnly
            aria-label={'확대'}
            disabled={zoom >= MAX_ZOOM}
            onClick={() => setZoom((current) => Math.min(MAX_ZOOM, current + ZOOM_STEP))}
          >
            +
          </Button>
        </div>
      </div>
      <div
        key={page}
        className={styles.viewport}
        role={'region'}
        aria-label={'문서 페이지 보기'}
        tabIndex={0}
      >
        <div
          className={styles.stage}
        >
          <div
            style={{
              width: `calc(min(100cqw, ${A4_WIDTH[orientation]}px) * ${zoom / 100})`
            }}
          >
            {children}
          </div>
        </div>
      </div>
      <div
        className={styles.toolbar}
      >
        <span>
          {pageLabel}
        </span>
        {navigation}
      </div>
    </div>
  );
}
