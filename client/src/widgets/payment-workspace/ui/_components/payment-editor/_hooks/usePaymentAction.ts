import {
  useEffect,
  useRef,
  useState
} from 'react';

type ActionChange = (close: (() => void) | null) => void;

/** PC는 부모 공통 모달 안의 확인 단계로 전환하고 닫을 때 원래 행동 버튼의 포커스를 복구합니다. */
export function usePaymentAction(onActionChange: ActionChange | undefined, onDismiss: () => void) {
  const [action, setAction] = useState<string | null>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const triggerRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    if (action)
      closeRef.current?.focus({
        preventScroll: true
      });
  }, [action]);

  useEffect(() => () => onActionChange?.(null), [onActionChange]);

  function closeAction() {
    setAction(null);
    onDismiss();
    onActionChange?.(null);
    requestAnimationFrame(() => {
      if (triggerRef.current?.isConnected)
        triggerRef.current.focus({
          preventScroll: true
        });
    });
  }

  function openAction(next: string) {
    triggerRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    setAction(next);
    onActionChange?.(closeAction);
  }

  return {
    action,
    openAction,
    closeAction,
    closeRef
  };
}
