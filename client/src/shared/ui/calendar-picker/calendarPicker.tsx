'use client';

import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type ReactNode
} from 'react';
import { formatMonthRange } from '@/shared/lib/month-range';
import {
  formatDateRange,
  getTodayDate
} from '@/shared/lib/date-range';
import { Button } from '@/shared/ui/button';
import { ServiceIcon } from '@/shared/ui/service-icon';
import { KOREAN_PUBLIC_HOLIDAYS } from './_constants/holidays';
import styles from './calendarPicker.module.css';

/** 월·날짜 선택을 같은 달력으로 제공하고 선택 후 호출 버튼으로 포커스를 돌려줍니다. */
export function CalendarPicker({
  label,
  value,
  onChange,
  mode = 'date',
  clearable = false,
  required = false,
  labelHidden = false,
  placeholder,
  triggerText,
  variant = 'default',
  showIcon = variant !== 'text',
  maxDate,
  rangeSelection,
  error,
  labelHelp,
  disabled = false
}: {
  labelHelp?: ReactNode;
  label: string;
  disabled?: boolean;
  value: string;
  onChange?: (value: string) => void;
  mode?: 'month' | 'date';
  clearable?: boolean;
  required?: boolean;
  labelHidden?: boolean;
  placeholder?: string;
  triggerText?: string;
  variant?: 'default' | 'input' | 'text';
  showIcon?: boolean;
  maxDate?: string | (() => string);
  rangeSelection?: { end: string; onChange: (start: string, end: string) => void };
  error?: string;
}) {
  const id = useId();
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const calendar = useRef<HTMLDivElement>(null);
  const selected = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  const [rangeStart, setRangeStart] = useState<string | null>(null);
  const [rangePreview, setRangePreview] = useState<string | null>(null);
  const [selectMonthRange, setSelectMonthRange] = useState(false);
  const canSwitchRange = Boolean(rangeSelection && mode === 'month' && onChange);
  const rangeMode = Boolean(rangeSelection && (!canSwitchRange || selectMonthRange));
  const [year, setYear] = useState(Number(value.slice(0, 4)) || new Date().getFullYear());
  const selectedMonth = Number(value.slice(5, 7));
  const [month, setMonth] = useState(selectedMonth || new Date().getMonth() + 1);
  const [choosingMonth, setChoosingMonth] = useState(mode === 'month');
  // 함수를 받으면 달력을 다시 열 때 한국시간 오늘의 상한을 새로 확인합니다.
  const maximum = typeof maxDate === 'function' ? maxDate() : maxDate;
  const maximumMonth = maximum?.slice(0, 7);
  const monthValue = `${year}-${String(month).padStart(2, '0')}`;
  const displayValue = triggerText ?? (rangeSelection
    ? mode === 'month' ? formatMonthRange({
      startMonth: value,
      endMonth: rangeSelection.end
    }) : formatDateRange({
      startDate: value,
      endDate: rangeSelection.end
    })
    : value ? `${value.slice(0, 4)}년 ${selectedMonth}월${mode === 'date' ? ` ${Number(value.slice(8, 10))}일` : ''}` : (placeholder ?? (mode === 'month' ? '전체 기간' : '날짜 선택')));
  const offset = new Date(year, month - 1, 1).getDay();
  const days = new Date(year, month, 0).getDate();
  const today = open ? getTodayDate() : '';

  /** 날짜 모드의 월 이동은 연도 경계를 함께 넘겨 잘못된 날짜 문자열을 만들지 않습니다. */
  function moveMonth(delta: number) {
    const next = new Date(year, month - 1 + delta, 1);
    const nextMonth = `${next.getFullYear()}-${String(next.getMonth() + 1).padStart(2, '0')}`;
    if (maximumMonth && nextMonth > maximumMonth)
      return;
    setYear(next.getFullYear());
    setMonth(next.getMonth() + 1);
  }

  // 선택 목록과 같은 최상위 Popover를 사용해 모달 스크롤에 잘리지 않게 하되 본문 경계를 지킵니다.
  useLayoutEffect(() => {
    const popup = calendar.current;
    const button = trigger.current;
    if (!popup || !button)
      return;
    if (!open) {
      const delay = window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 180;
      const timer = window.setTimeout(() => {
        if (popup.matches(':popover-open'))
          popup.hidePopover();
      }, delay);

      return () => window.clearTimeout(timer);
    }
    if (!popup.matches(':popover-open'))
      popup.showPopover();

    /** 설정한 정렬과 너비를 기준으로 본문·모달 및 뷰포트 안에 달력을 배치합니다. */
    function positionCalendar() {
      if (!popup || !button)
        return;
      const anchor = button.getBoundingClientRect();
      const boundary = button.closest('dialog[open], main')?.getBoundingClientRect();
      const viewport = window.visualViewport;
      const viewportLeft = viewport?.offsetLeft ?? 0;
      const viewportTop = viewport?.offsetTop ?? 0;
      const viewportRight = viewportLeft + (viewport?.width ?? window.innerWidth);
      const viewportBottom = viewportTop + (viewport?.height ?? window.innerHeight);
      const left = Math.max(viewportLeft + 8, (boundary?.left ?? viewportLeft) + 8);
      const right = Math.min(viewportRight - 8, (boundary?.right ?? viewportRight) - 8);
      const top = Math.max(viewportTop + 8, (boundary?.top ?? viewportTop) + 8);
      const bottom = Math.min(viewportBottom - 8, boundary?.bottom ?? viewportBottom - 8);
      const presentation = getComputedStyle(popup);
      const preferredWidth = Number.parseFloat(presentation.getPropertyValue('--calendar-popover-width'));
      const width = Math.min(preferredWidth > 0 ? preferredWidth : (rangeMode ? 336 : 280), right - left);
      popup.style.width = `${width}px`;
      const below = bottom - anchor.bottom - 6;
      const above = anchor.top - top - 6;
      const openAbove = below < popup.scrollHeight && above > below;
      const fitsBeside = popup.scrollHeight <= Math.max(above, below);
      const maxHeight = Math.max(80, fitsBeside ? (openAbove ? above : below) : bottom - top);
      popup.style.maxHeight = `${maxHeight}px`;
      const height = Math.min(popup.scrollHeight, maxHeight);
      const anchorLeft = presentation.getPropertyValue('--calendar-popover-align').trim() === 'center'
        ? anchor.left + (anchor.width - width) / 2
        : anchor.left;
      popup.style.left = `${Math.max(left, Math.min(anchorLeft, right - width))}px`;
      const idealTop = openAbove ? anchor.top - height - 6 : anchor.bottom + 6;
      popup.style.top = `${Math.max(top, Math.min(idealTop, bottom - height))}px`;
    }

    positionCalendar();
    const observer = new ResizeObserver(positionCalendar);
    observer.observe(button);
    observer.observe(popup);
    window.addEventListener('resize', positionCalendar);
    window.addEventListener('scroll', positionCalendar, true);
    window.visualViewport?.addEventListener('resize', positionCalendar);

    return () => {
      observer.disconnect();
      window.removeEventListener('resize', positionCalendar);
      window.removeEventListener('scroll', positionCalendar, true);
      window.visualViewport?.removeEventListener('resize', positionCalendar);
    };
  }, [open, year, month, choosingMonth, rangeMode]);

  useEffect(() => {
    if (!open)
      return;
    const focusTarget = selected.current?.disabled ? calendar.current?.querySelector<HTMLButtonElement>('button:not(:disabled)') : selected.current;
    (focusTarget ?? trigger.current)?.focus();

    function outside(event: PointerEvent) {
      if (event.target instanceof Node && !root.current?.contains(event.target))
        setOpen(false);
    }

    document.addEventListener('pointerdown', outside);

    return () => document.removeEventListener('pointerdown', outside);
  }, [open, choosingMonth]);

  /** 범위 조회는 첫 날짜를 기억하고 두 번째 날짜가 정해지면 바로 적용합니다. */
  function choose(nextValue: string) {
    if (nextValue && maximum && nextValue > (mode === 'month' ? maximum.slice(0, 7) : maximum))
      return;
    if (rangeSelection && rangeMode) {
      if (!rangeStart) {
        setRangeStart(nextValue);

        return;
      }
      const [start, end] = [rangeStart, nextValue].sort();
      rangeSelection.onChange(start, end);
    } else {
      onChange?.(nextValue);
    }
    setOpen(false);
    trigger.current?.focus();
  }

  return (
    <div
      className={styles.picker}
      data-variant={variant}
      data-mode={mode}
      data-range={rangeMode || undefined}
      ref={root}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget))
          setOpen(false);
      }}
      onKeyDown={(event) => {
        if (event.key !== 'Escape' || !open)
          return;
        event.preventDefault();
        event.stopPropagation();
        setOpen(false);
        trigger.current?.focus();
      }}
    >
      <div
        id={`${id}-label`}
        className={styles.label}
        data-hidden={labelHidden || undefined}
      >
        {labelHelp}
        {label}
        {required && (
          <span
            className={styles.required}
            aria-hidden={'true'}
          >
            {' '}
            *
          </span>
        )}
      </div>
      <Button
        ref={trigger}
        disabled={disabled}
        variant={'outline'}
        tone={'neutral'}
        className={styles.trigger}
        aria-label={`${label}: ${displayValue}`}
        aria-haspopup={'dialog'}
        aria-expanded={open}
        aria-controls={open ? id : undefined}
        aria-invalid={Boolean(error) || undefined}
        aria-describedby={error ? `${id}-error` : undefined}
        onClick={() => {
          const latest = typeof maxDate === 'function' ? maxDate() : maxDate;
          const selectedValue = rangeSelection?.end ?? value;
          const initial = latest && (!selectedValue || selectedValue > latest) ? latest : selectedValue;
          setRangeStart(null);
          setRangePreview(null);
          setSelectMonthRange(Boolean(rangeSelection && rangeSelection.end !== value));
          setYear(Number(initial.slice(0, 4)) || new Date().getFullYear());
          setMonth(Number(initial.slice(5, 7)) || new Date().getMonth() + 1);
          setChoosingMonth(mode === 'month');
          setOpen((previous) => !previous);
        }}
      >
        {showIcon && (
          <ServiceIcon
            className={styles['calendar-icon']}
            name={'closing'}
            size={18}
          />
        )}
        <span
          className={styles.value}
        >
          {displayValue}
        </span>
        <ServiceIcon
          className={styles.chevron}
          name={'chevron'}
          direction={'down'}
          size={16}
        />
      </Button>
      {error && (
        <p
          id={`${id}-error`}
          className={styles.error}
        >
          {error}
        </p>
      )}
      <div
        id={id}
        ref={calendar}
        popover={'manual'}
        data-open={open}
        aria-hidden={!open}
        inert={!open}
        role={'dialog'}
        aria-label={rangeSelection ? `${label} 선택` : undefined}
        aria-labelledby={rangeSelection ? undefined : `${id}-label`}
        className={styles.calendar}
      >
        {canSwitchRange && (
          <div
            className={styles['month-choice']}
            role={'group'}
            aria-label={'월 선택 방식'}
          >
            <Button
              variant={selectMonthRange ? 'ghost' : 'primary'}
              size={'sm'}
              aria-pressed={!selectMonthRange}
              onClick={() => {
                setRangeStart(null);
                setSelectMonthRange(false);
              }}
            >
              한 달
            </Button>
            <Button
              variant={selectMonthRange ? 'primary' : 'ghost'}
              size={'sm'}
              aria-pressed={selectMonthRange}
              onClick={() => {
                setRangeStart(null);
                setSelectMonthRange(true);
              }}
            >
              여러 달
            </Button>
          </div>
        )}
        <div
          className={styles.year}
        >
          <Button
            variant={'ghost'}
            iconOnly
            size={'sm'}
            aria-label={choosingMonth ? '이전 연도' : '이전 달'}
            disabled={year <= 1000}
            onClick={() => choosingMonth ? setYear(year - 1) : moveMonth(-1)}
          >
            <ServiceIcon
              name={'chevron'}
              direction={'left'}
              size={18}
            />
          </Button>
          <Button
            variant={'ghost'}
            aria-label={'연월 선택'}
            onClick={() => setChoosingMonth(true)}
          >
            {`${year}년${choosingMonth ? '' : ` ${month}월`}`}
          </Button>
          <Button
            variant={'ghost'}
            iconOnly
            size={'sm'}
            aria-label={choosingMonth ? '다음 연도' : '다음 달'}
            disabled={year >= 9998 || Boolean(maximumMonth && (choosingMonth ? year >= Number(maximumMonth.slice(0, 4)) : monthValue >= maximumMonth))}
            onClick={() => choosingMonth ? setYear(year + 1) : moveMonth(1)}
          >
            <ServiceIcon
              name={'chevron'}
              size={18}
            />
          </Button>
        </div>
        {choosingMonth ? (
          <div
            className={styles.months}
          >
            {Array.from({
              length: 12
            }, (_, index) => index + 1).map((month) => {
              const monthValue = `${year}-${String(month).padStart(2, '0')}`;
              const first = rangeMode ? rangeStart ?? value : rangeSelection?.end ?? value;
              const last = rangeMode ? rangeStart ?? rangeSelection?.end ?? value : first;
              const edge = monthValue === first || monthValue === last;
              const between = rangeMode && monthValue > first && monthValue < last;
              const activeMonth = Number((rangeSelection?.end ?? value).slice(5, 7)) || 1;

              return (
                <Button
                  key={month}
                  ref={month === activeMonth ? selected : undefined}
                  variant={edge ? 'primary' : 'ghost'}
                  aria-label={`${year}년 ${month}월`}
                  aria-pressed={edge || between}
                  data-range-edge={rangeMode && edge || undefined}
                  data-range-between={between || undefined}
                  disabled={Boolean(maximumMonth && monthValue > maximumMonth)}
                  onClick={() => {
                    if (mode === 'month') {
                      choose(monthValue);

                      return;
                    }
                    setMonth(month);
                    setChoosingMonth(false);
                  }}
                >
                  {month}
                  월
                </Button>
              );
            })}
          </div>
        ) : (
          <div
            className={styles.days}
          >
            {['일', '월', '화', '수', '목', '금', '토'].map((day) => (
              <span
                key={day}
                data-weekend={day === '일' ? 'sunday' : day === '토' ? 'saturday' : undefined}
              >
                {day}
              </span>
            ))}
            {Array.from({
              length: offset
            }, (_, index) => (
              <span
                key={`blank-${index}`}
              />
            ))}
            {Array.from({
              length: days
            }, (_, index) => index + 1).map((day) => {
              const date = `${monthValue}-${String(day).padStart(2, '0')}`;
              const first = rangeStart ?? value;
              const last = rangeStart ? rangePreview ?? rangeStart : rangeSelection?.end ?? value;
              const [start, end] = first <= last ? [first, last] : [last, first];
              const edge = date === first || date === last;
              const between = Boolean(rangeSelection && date > start && date < end);
              const focusValue = rangeSelection?.end ?? value;
              const isToday = date === today;
              const isHoliday = KOREAN_PUBLIC_HOLIDAYS.has(date);
              const weekday = (offset + day - 1) % 7;
              const weekend = weekday === 0 ? 'sunday' : weekday === 6 ? 'saturday' : undefined;
              const focusDay = date === focusValue || (!focusValue.startsWith(monthValue) && day === 1);

              return (
                <Button
                  key={date}
                  ref={focusDay ? selected : undefined}
                  variant={edge ? 'primary' : 'ghost'}
                  size={'sm'}
                  aria-label={`${year}년 ${month}월 ${day}일`}
                  aria-current={isToday ? 'date' : undefined}
                  title={isHoliday ? '공휴일' : undefined}
                  data-holiday={isHoliday || undefined}
                  data-weekend={weekend}
                  data-today={isToday || undefined}
                  aria-pressed={rangeStart ? date === rangeStart : edge || between}
                  data-range-edge={rangeMode && edge || undefined}
                  data-range-between={between || undefined}
                  data-range-start={rangeMode && date === start || undefined}
                  data-range-end={rangeMode && date === end || undefined}
                  onPointerEnter={rangeMode ? () => {
                    if (rangeStart)
                      setRangePreview(date);
                  } : undefined}
                  onPointerLeave={rangeMode ? () => setRangePreview(null) : undefined}
                  disabled={Boolean(maximum && date > maximum)}
                  onClick={() => choose(date)}
                >
                  {day}
                  {isToday && (
                    <span
                      aria-hidden={'true'}
                    >
                      오늘
                    </span>
                  )}
                </Button>
              );
            })}
          </div>
        )}
        {clearable && (
          <Button
            variant={'text'}
            size={'sm'}
            onClick={() => choose('')}
          >
            전체 기간
          </Button>
        )}
      </div>
    </div>
  );
}
