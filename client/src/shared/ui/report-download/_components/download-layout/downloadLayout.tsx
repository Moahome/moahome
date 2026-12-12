'use client';

import {
  ModalCloseButton,
  ClientModal
} from '@/shared/ui/client-modal';

import {
  useId,
  type ReactNode
} from 'react';

import styles from './downloadLayout.module.css';

/** 자료·형식별 처리는 호출자가 맡고 모든 다운로드의 헤더·본문·푸터와 표시 방식을 통일합니다. */
export function DownloadLayout({
  title,
  controls,
  children,
  footer,
  presentation = 'modal',
  documentPreview = false,
  busy = false,
  closeLabel = '다운로드 미리보기 닫기',
  onClose
}: {
  title: string;
  controls?: ReactNode;
  children: ReactNode;
  footer: ReactNode;
  presentation?: 'modal' | 'page';
  documentPreview?: boolean;
  busy?: boolean;
  closeLabel?: string;
  onClose: () => void;
}) {
  const titleId = useId();
  const content = (
    <>
      <header
        className={styles.header}
      >
        <h2
          id={titleId}
        >
          {title}
        </h2>
        {presentation === 'modal' && (
          <ModalCloseButton
            aria-label={closeLabel}
            disabled={busy}
            onClick={onClose}
          />
        )}
      </header>
      <div
        className={styles.body}
      >
        {controls && (
          <div
            className={styles.controls}
          >
            {controls}
          </div>
        )}
        <div
          className={styles.preview}
          tabIndex={presentation === 'modal' && !documentPreview ? 0 : undefined}
        >
          {children}
        </div>
      </div>
      <footer
        className={styles.footer}
      >
        {footer}
      </footer>
    </>
  );

  if (presentation === 'page')
    return (
      <section
        className={styles.page}
        aria-labelledby={titleId}
      >
        {content}
      </section>
    );

  return (
    <ClientModal
      className={styles.modal}
      data-document-preview={documentPreview || undefined}
      onClose={onClose}
      busy={busy}
      aria-labelledby={titleId}
    >
      {content}
    </ClientModal>
  );
}
