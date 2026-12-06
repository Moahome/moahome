'use client';

import {
  useEffect,
  useId,
  useRef,
  type ComponentPropsWithoutRef,
  type ReactNode,
  type RefObject
} from 'react';
import styles from './clientModal.module.css';
import { ClientModalContext } from './clientModalContext';
import { ModalCloseButton } from './modalCloseButton';

interface ClientModalProps extends Omit<ComponentPropsWithoutRef<'dialog'>, 'open' | 'onCancel' | 'onClose'> {
  onClose: () => void;
  busy?: boolean;
  closeOnOutsideClick?: boolean;
  initialFocusRef?: RefObject<HTMLElement | null>;
  fallbackFocusRef?: RefObject<HTMLElement | null>;
  heading?: string;
  headingDecoration?: ReactNode;
  actions?: ReactNode;
}

/** 네이티브 모달의 포커스 제한·스크롤 잠금·중첩 닫기와 원래 조작 위치 복귀를 공통으로 처리합니다. */
export function ClientModal({
  onClose,
  busy = false,
  closeOnOutsideClick = false,
  initialFocusRef,
  fallbackFocusRef,
  heading,
  headingDecoration,
  actions,
  children,
  onClick,
  onPointerDown,
  className,
  ...dialogProps
}: ClientModalProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const headingId = useId();
  const focusRef = initialFocusRef ?? (heading ? closeRef : undefined);
  const outsidePointerDown = useRef(false);

  useEffect(() => {
    const dialog = dialogRef.current;
    const previousFocus = document.activeElement;
    const previousDialog = previousFocus?.closest('dialog[open]');
    const fallbackFocus = fallbackFocusRef?.current;
    const previousOverflow = document.body.style.overflow;
    // 중첩된 삭제 확인은 부모 모달이 소유한 스크롤 잠금을 해제하지 않습니다.
    const ownsScrollLock = !document.querySelector('dialog[open]');
    dialog?.showModal();
    if (ownsScrollLock)
      document.body.style.overflow = 'hidden';
    focusRef?.current?.focus({
      preventScroll: true
    });

    return () => {
      dialog?.close();
      if (ownsScrollLock)
        document.body.style.overflow = previousOverflow;
      // 삭제로 이전 버튼이 사라졌거나 비활성화되면 지정한 대체 버튼·부모 창으로 돌아갑니다.
      const canRestoreFocus = previousFocus instanceof HTMLElement && previousFocus.isConnected && !previousFocus.matches(':disabled');
      const nextFocus = canRestoreFocus ? previousFocus : (fallbackFocus ?? previousDialog?.querySelector<HTMLElement>('button:not(:disabled)'));
      nextFocus?.focus({
        preventScroll: true
      });
    };
  }, [focusRef, fallbackFocusRef]);

  return (
    <dialog
      {...dialogProps}
      className={[styles.dialog, heading && styles.panel, className].filter(Boolean).join(' ')}
      aria-labelledby={heading ? headingId : dialogProps['aria-labelledby']}
      ref={dialogRef}
      onPointerDown={(event) => {
        onPointerDown?.(event);
        const bounds = event.currentTarget.getBoundingClientRect();
        outsidePointerDown.current = event.target === event.currentTarget
          && (event.clientX < bounds.left || event.clientX > bounds.right || event.clientY < bounds.top || event.clientY > bounds.bottom);
      }}
      onClick={(event) => {
        onClick?.(event);
        if (!closeOnOutsideClick || busy || event.defaultPrevented || !outsidePointerDown.current)
          return;
        const bounds = event.currentTarget.getBoundingClientRect();
        // 모달 안에서 시작한 드래그와 내부 여백 클릭은 닫기로 처리하지 않습니다.
        const outside = event.target === event.currentTarget
          && (event.clientX < bounds.left || event.clientX > bounds.right || event.clientY < bounds.top || event.clientY > bounds.bottom);
        if (outside)
          onClose();
      }}
      onCancel={(event) => {
        event.preventDefault();
        event.stopPropagation();
        if (!busy)
          onClose();
      }}
    >
      <ClientModalContext.Provider
        value={true}
      >
        {heading && (
          <header>
            {headingDecoration}
            <h2
              id={headingId}
            >
              {heading}
            </h2>
            <ModalCloseButton
              ref={closeRef}
              aria-label={`${heading} 닫기`}
              disabled={busy}
              onClick={onClose}
            />
          </header>
        )}
        {children}
        {heading && actions && (
          <footer>
            {actions}
          </footer>
        )}
      </ClientModalContext.Provider>
    </dialog>
  );
}
