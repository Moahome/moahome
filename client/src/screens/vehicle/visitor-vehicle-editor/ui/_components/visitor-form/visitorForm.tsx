'use client';

import { Button } from '@/shared/ui/button';
import {
  Dropdown,
  Input
} from '@/shared/ui/form-controls';
import { CalendarPicker } from '@/shared/ui/calendar-picker';
import { Toast } from '@/shared/ui/toast';
import { ListCard } from '@/shared/ui/list-card';
import { type VisitorVehicle } from '@/features/vehicle-management';
import type { UnitList } from '@/features/unit-management';
import { useVisitorForm } from '../../_hooks/useVisitorForm';
import { VISITOR_STATUS_LABELS } from '../../_constants/visitorLabels';
import styles from './visitorForm.module.css';

/** 공통 입력·카드로 방문 세대와 날짜 기준 허용 기간을 구성합니다. */
export function VisitorForm({
  propertyId, units, vehicle, receivedAt, onSaved, onReload
}: {
  propertyId: string; units: UnitList; vehicle?: VisitorVehicle; receivedAt: number;
  onSaved: (action: 'saved' | 'extended' | 'released') => void; onReload: () => void;
}) {
  const form = useVisitorForm(propertyId, units, vehicle, receivedAt, onSaved);
  const disabled = form.locked || form.readOnly;

  return (
    <>
      <form
        onSubmit={form.submit}
        noValidate
      >
        {form.status && <p
          className={styles.status}
                        >
          현재 상태:
          <strong>
            {VISITOR_STATUS_LABELS[form.status]}
          </strong>
        </p>}
        {vehicle?.needsReview && <p
          className={styles.notice}
          role={'status'}
                                 >
          방문 세대 또는 동을 확인해주세요. 유효한 소속으로 정정한 뒤 기간을 연장할 수 있어요.
        </p>}
        {form.readOnly && <p
          className={styles.notice}
                          >
          만료되거나 해제된 방문은 변경할 수 없어요. 다시 방문하려면 목록에서 새로 등록해주세요.
        </p>}
        <ListCard>
          <header
            className={styles.heading}
          >
            <h2>
              차량 정보
            </h2>
            <p>
              차량번호는 필수이며 차종·색상·메모는 선택 항목이에요.
            </p>
          </header>
          <fieldset
            className={styles.fields}
            disabled={disabled}
          >
            <div
              className={styles.wide}
            >
              <Input
                label={'차량번호'}
                required
                placeholder={'예: 123가4567'}
                value={form.values.plateNumber}
                onChange={(event) => form.change('plateNumber', event.target.value)}
                error={form.attempted ? form.errors.plateNumber : undefined}
                autoComplete={'off'}
              />
            </div>
            <Input
              label={'차종'}
              placeholder={'예: 쏘나타'}
              value={form.values.model}
              onChange={(event) => form.change('model', event.target.value)}
              error={form.attempted ? form.errors.model : undefined}
            />
            <Input
              label={'색상'}
              placeholder={'예: 흰색'}
              value={form.values.color}
              onChange={(event) => form.change('color', event.target.value)}
              error={form.attempted ? form.errors.color : undefined}
            />
            <div
              className={styles.wide}
            >
              <Input
                label={'메모'}
                description={'선택 항목 · 500자 이내'}
                value={form.values.memo}
                onChange={(event) => form.change('memo', event.target.value)}
                error={form.attempted ? form.errors.memo : undefined}
              />
            </div>
          </fieldset>
        </ListCard>
        <ListCard
          className={styles.affiliation}
        >
          <header
            className={styles.heading}
          >
            <h2>
              방문 세대
            </h2>
            <p>
              방문할 세대를 선택해주세요.
            </p>
          </header>
          <fieldset
            className={styles.fields}
            disabled={disabled}
          >
            {units.hasBuildings && <Dropdown
              label={'동'}
              required
              placeholder={'동 선택'}
              value={form.values.buildingId}
              options={form.buildingOptions}
              onChange={(value) => form.change('buildingId', value)}
                                   />}
            <Dropdown
              label={units.hasBuildings ? '호수' : '세대'}
              required
              placeholder={'세대 선택'}
              value={form.values.unitId}
              options={form.unitOptions}
              onChange={(value) => form.change('unitId', value)}
              error={form.attempted ? form.errors.unitId : undefined}
            />
          </fieldset>
        </ListCard>
        <ListCard
          className={styles.period}
        >
          <header
            className={styles.heading}
          >
            <h2>
              허용 기간
            </h2>
            <p>
              시작일을 첫날로 계산해요. 오늘 1일 등록은 내일 0시까지 허용해요.
            </p>
          </header>
          <fieldset
            className={styles.fields}
            disabled={disabled}
          >
            <CalendarPicker
              label={'시작일'}
              required
              variant={'input'}
              value={form.values.startDate}
              onChange={(value) => form.change('startDate', value)}
              disabled={disabled || form.startLocked}
              error={form.attempted ? form.errors.startDate : undefined}
            />
            <Input
              label={'허용 일수'}
              required
              type={'number'}
              inputMode={'numeric'}
              min={1}
              max={365}
              step={1}
              description={'1~365일'}
              value={form.values.allowedDays}
              onChange={(event) => form.change('allowedDays', event.target.value)}
              error={form.attempted ? form.errors.allowedDays : undefined}
            />
          </fieldset>
          {form.startLocked && <p
            className={styles.status}
                               >
            이미 시작한 방문의 시작일은 변경할 수 없어요.
          </p>}
          {form.endDate && <div
            className={styles.preview}
            role={'status'}
            aria-label={'허용 기간 미리보기'}
                           >
            <strong>
              {form.values.startDate}
              {' '}
              ~
              {' '}
              {form.endDate}
              {' '}
              ·
              {' '}
              {form.values.allowedDays}
              일
            </strong>
            <p>
              {`한국시간 ${form.endDate}까지 주차를 허용해요. 실제 입출차 기록과는 별개예요.`}
            </p>
          </div>}
        </ListCard>
        {form.uncertain && <p
          className={styles.notice}
          role={'alert'}
                           >
          저장 결과를 확인하는 동안 입력을 유지해요. 다시 확인을 눌러주세요.
        </p>}
        {form.conflict && <p
          className={styles.notice}
          role={'alert'}
                          >
          최신 정보를 확인한 뒤 다시 진행해주세요.
        </p>}
        {(!form.readOnly || form.uncertain || form.conflict) && <footer
          className={styles.actions}
                                                                >
          <div
            className={styles.save}
          >
            {form.conflict ? <Button
              onClick={onReload}
                             >
              최신 정보 확인
            </Button> : <Button
              type={'submit'}
              tone={vehicle ? 'success' : undefined}
              loading={form.busy}
                        >
              {form.uncertain ? '다시 확인' : vehicle ? '저장' : '등록'}
            </Button>}
          </div>
        </footer>}
      </form>
      {form.message && <Toast
        key={form.message}
        tone={'error'}
        message={form.message}
        onClose={() => form.setMessage('')}
                       />}
    </>
  );
}
