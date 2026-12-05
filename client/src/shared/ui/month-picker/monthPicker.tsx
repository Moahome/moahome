'use client';

import { Button } from '@/shared/ui/button';
import { CalendarPicker } from '@/shared/ui/calendar-picker';
import { ServiceIcon } from '@/shared/ui/service-icon';
import styles from './monthPicker.module.css';

/** 한 달 선택을 공용 달력에 맡기고 월 이동이 필요한 화면에만 좌우 버튼을 표시합니다. */
export function MonthPicker({
  navigation = false,
  latestMonth,
  rangeStart,
  onRangeChange,
  variant = navigation ? 'text' : 'default',
  ...props
}: {
  label: string;
  value: string;
  onChange: (month: string) => void;
  clearable?: boolean;
  labelHidden?: boolean;
  disabled?: boolean;
  required?: boolean;
  placeholder?: string;
  variant?: 'default' | 'input' | 'text';
  navigation?: boolean;
  latestMonth?: string;
  rangeStart?: string;
  onRangeChange?: (start: string, end: string) => void;
}) {
  const calendar = (
    <CalendarPicker
      {...props}
      mode={'month'}
      variant={variant}
      value={rangeStart ?? props.value}
      rangeSelection={onRangeChange ? {
        end: props.value,
        onChange: onRangeChange
      } : undefined}
    />
  );
  if (!navigation)
    return calendar;

  /** 월초에서 이동해 12월과 1월 사이에서도 월 단위로 조회합니다. */
  function move(offset: number) {
    const month = shiftMonth(props.value, offset);
    if (rangeStart && onRangeChange && rangeStart !== props.value) {
      onRangeChange(shiftMonth(rangeStart, offset), month);

      return;
    }
    props.onChange(month);
  }

  return (
    <div
      className={styles.navigation}
      data-calendar-variant={variant}
    >
      <Button
        variant={'ghost'}
        iconOnly
        aria-label={'이전 달'}
        disabled={props.disabled || !props.value || (rangeStart ?? props.value) <= '1000-01'}
        onClick={() => move(-1)}
      >
        <ServiceIcon
          name={'chevron'}
          direction={'left'}
          size={18}
        />
      </Button>
      {calendar}
      <Button
        variant={'ghost'}
        iconOnly
        aria-label={'다음 달'}
        disabled={props.disabled || !props.value || props.value >= (latestMonth ?? '9999-12')}
        onClick={() => move(1)}
      >
        <ServiceIcon
          name={'chevron'}
          size={18}
        />
      </Button>
    </div>
  );
}

function shiftMonth(value: string, offset: number) {
  const date = new Date(`${value}-01T00:00:00Z`);
  date.setUTCMonth(date.getUTCMonth() + offset);

  return date.toISOString().slice(0, 7);
}
