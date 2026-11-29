'use client';

import { Button } from '@/shared/ui/button';
import {
  Dropdown,
  Input
} from '@/shared/ui/form-controls';
import { Toast } from '@/shared/ui/toast';
import { ListCard } from '@/shared/ui/list-card';
import type { UnitList } from '@/features/unit-management';
import type { ResidentRow } from '@/features/resident-management';
import type { ResidentVehicle } from '@/features/vehicle-management';
import { useVehicleForm } from '../../_hooks/useVehicleForm';
import styles from './vehicleForm.module.css';

/** 등록·수정에서 같은 공통 입력과 저장 동작을 사용하며 연락처는 수집하지 않습니다. */
export function VehicleForm({
  propertyId, units, residents, vehicle, onSaved, onReload
}: { propertyId: string; units: UnitList; residents: ResidentRow[]; vehicle?: ResidentVehicle; onSaved: (released?: boolean) => void; onReload: () => void }) {
  const form = useVehicleForm(propertyId, units, residents, vehicle, onSaved);
  const readOnly = vehicle?.status === 'RELEASED';
  const disabled = form.busy || form.uncertain || form.conflict || readOnly;

  return (
    <>
      <form
        onSubmit={form.submit}
        noValidate
      >
        {vehicle?.needsReview && (
        <p
          className={styles.notice}
          role={'status'}
        >
          기존 세대 또는 주민의 소속을 확인해주세요. 현재 세대·주민을 선택해 수정해주세요. 등록 해제는 상세에서 할 수 있어요.
        </p>
        )}
        {readOnly && (
        <p
          className={styles.notice}
        >
          등록 해제된 차량이에요. 다시 사용하려면 새 차량으로 등록해주세요.
        </p>
        )}
        <ListCard>
          <header
            className={styles.heading}
          >
            <h2>
              차량 정보
            </h2>
            <p>
              차량번호와 소속 세대는 필수 항목이에요.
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
                placeholder={'차량 구분에 필요한 내용을 입력해주세요.'}
                value={form.values.memo}
                onChange={(event) => form.change('memo', event.target.value)}
                error={form.attempted ? form.errors.memo : undefined}
                description={'선택 항목 · 500자 이내'}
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
              소속 정보
            </h2>
            <p>
              세대를 선택한 뒤 해당 세대의 주민을 연결할 수 있어요.
            </p>
          </header>
          <fieldset
            className={styles.fields}
            disabled={disabled}
          >
            {units.hasBuildings && (
            <Dropdown
              label={'동'}
              required
              placeholder={'동 선택'}
              value={form.values.buildingId}
              options={form.buildingOptions}
              onChange={(value) => form.change('buildingId', value)}
            />
            )}
            <Dropdown
              label={units.hasBuildings ? '호수' : '세대'}
              required
              placeholder={'세대 선택'}
              value={form.values.unitId}
              options={form.unitOptions}
              onChange={(value) => form.change('unitId', value)}
              error={form.attempted ? form.errors.unitId : undefined}
            />
            <div
              className={styles.wide}
            >
              <Dropdown
                label={'연결 주민'}
                value={form.values.residentId}
                options={form.residentOptions}
                onChange={(value) => form.change('residentId', value)}
                disabled={!form.values.unitId || disabled}
                error={form.attempted ? form.errors.residentId : undefined}
                description={'주민을 연결하지 않아도 차량을 등록할 수 있어요.'}
              />
            </div>
          </fieldset>
        </ListCard>
        {form.uncertain && (
        <p
          className={styles.notice}
          role={'alert'}
        >
          저장 결과를 확인하는 동안 입력을 유지해요. 다시 확인을 눌러주세요.
        </p>
        )}
        {form.conflict && (
        <p
          className={styles.notice}
          role={'alert'}
        >
          다른 변경이 있어요. 최신 정보를 확인한 뒤 다시 수정해주세요.
        </p>
        )}
        {!readOnly && (
        <footer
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
        </footer>
        )}
      </form>
      {form.message && (
      <Toast
        key={form.message}
        tone={'error'}
        message={form.message}
        onClose={() => form.setMessage('')}
      />
      )}
    </>
  );
}
