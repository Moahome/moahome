'use client';

import type { DateRange } from '@/shared/lib/date-range';
import { CalendarPicker } from '@/shared/ui/calendar-picker';

/** 실제 거래일의 양 끝을 같은 달력에서 선택하고 완료한 범위를 즉시 적용합니다. */
export function DateRangePicker({
  value,
  onChange,
  label = '조회 기간',
  labelHidden,
  disabled,
  variant = 'input'
}: {
  value: DateRange;
  onChange: (value: DateRange) => void;
  label?: string;
  labelHidden?: boolean;
  disabled?: boolean;
  variant?: 'input' | 'text';
}) {
  return (
    <CalendarPicker
      label={label}
      labelHidden={labelHidden}
      disabled={disabled}
      variant={variant}
      showIcon
      value={value.startDate}
      rangeSelection={{
        end: value.endDate,
        onChange: (startDate, endDate) => onChange({
          startDate,
          endDate
        })
      }}
    />
  );
}
