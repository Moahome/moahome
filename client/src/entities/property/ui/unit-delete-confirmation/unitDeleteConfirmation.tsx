'use client';

import type {
  ReactNode,
  RefObject
} from 'react';
import { Button } from '@/shared/ui/button';
import { ClientModal } from '@/shared/ui/client-modal';

/** 세대·동·관리비 항목 삭제에 같은 확인 절차를 제공하고 중첩 창의 닫기·포커스 복귀를 처리합니다. */
export function UnitDeleteConfirmation({
  label,
  title = '세대 삭제 확인',
  description,
  children,
  fallbackFocusRef,
  onConfirm,
  onClose,
  busy = false,
  errorMessage = '',
}: {
  label: string;
  title?: string;
  description?: string;
  children?: ReactNode;
  fallbackFocusRef?: RefObject<HTMLElement | null>;
  onConfirm: () => void;
  onClose: () => void;
  busy?: boolean;
  errorMessage?: string;
}) {
  return (
    <ClientModal
      fallbackFocusRef={fallbackFocusRef}
      onClose={onClose}
      busy={busy}
      heading={title}
      role={'alertdialog'}
      aria-describedby={description ? 'unit-delete-description unit-delete-note' : 'unit-delete-description'}
      actions={(
        <Button
          variant={'outline'}
          tone={'danger'}
          loading={busy}
          onClick={onConfirm}
        >
          삭제
        </Button>
      )}
    >
      <p
        id={'unit-delete-description'}
      >
        <strong>
          {label}
        </strong>
        를 삭제할까요?
      </p>
      {description && (
        <p
          id={'unit-delete-note'}
        >
          {description}
        </p>
      )}
      {children}
      {errorMessage && (
        <p
          role={'alert'}
        >
          {errorMessage}
        </p>
      )}
    </ClientModal>
  );
}
