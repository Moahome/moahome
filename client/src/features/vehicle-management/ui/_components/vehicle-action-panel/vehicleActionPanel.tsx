import { Button } from '@/shared/ui/button';
import { Input } from '@/shared/ui/form-controls';
import type { ResidentVehicle } from '../../../api/vehicleApiTypes';
import type { VisitorVehicle } from '../../../api/visitorVehicleApiTypes';
import type { useVehicleDetailActions } from '../../_hooks/useVehicleDetailActions';
import styles from './vehicleActionPanel.module.css';

/** 모달을 새로 만들지 않고 상세 안에서 해제 확인·연장 입력을 표시합니다. */
export function VehicleActionPanel({
  vehicle, actions, canEdit
}: {
  vehicle: ResidentVehicle | VisitorVehicle; actions: ReturnType<typeof useVehicleDetailActions>; canEdit: boolean;
}) {
  const extending = actions.panel === 'extend';
  const visitor = 'startDate' in vehicle ? vehicle : undefined;
  const locked = actions.busy || actions.uncertain;

  return (
    <div
      className={styles.panel}
    >
      <p>
        <strong>
          {vehicle.plateNumber}
        </strong>
        {extending && visitor ? ` · 현재 ${visitor.endDate}까지` : ' 차량의 등록을 해제할까요?'}
      </p>
      {!extending && <p
        className={styles.description}
                     >
        해제한 기록은 남아 있으며, 다시 등록하려면 새로 등록해주세요.
      </p>}
      {extending && visitor && (
        <>
          <Input
            label={'추가 일수'}
            required
            type={'number'}
            inputMode={'numeric'}
            min={1}
            max={365 - visitor.allowedDays}
            step={1}
            value={actions.days}
            onChange={(event) => actions.setDays(event.target.value)}
            disabled={locked || actions.conflict || !canEdit}
            error={actions.extensionError}
            description={`최초 시작일부터 총 365일까지 · 최대 ${365 - visitor.allowedDays}일 추가`}
          />
          {actions.extendedEndDate && <p
            className={styles.preview}
            role={'status'}
                                      >
            {`연장 후 ${actions.extendedEndDate}까지 · 총 ${visitor.allowedDays + Number(actions.days)}일`}
          </p>}
        </>
      )}
      {actions.uncertain && <p
        role={'alert'}
                            >
        처리 결과를 확인하지 못했어요. 같은 요청으로 다시 확인해주세요.
      </p>}
      {!canEdit && !actions.uncertain && <p
        role={'alert'}
                                         >
        이미 만료되거나 해제된 차량이에요. 최신 정보를 확인해주세요.
      </p>}
      <footer
        className={styles.actions}
      >
        <Button
          variant={'outline'}
          disabled={locked}
          onClick={actions.close}
        >
          취소
        </Button>
        {actions.conflict ? <Button
          onClick={() => void actions.refresh()}
                            >
          최신 정보 확인
        </Button> : (
          <Button
            variant={extending ? 'primary' : 'outline'}
            tone={extending ? undefined : 'danger'}
            loading={actions.busy}
            disabled={!canEdit && !actions.uncertain}
            onClick={() => void actions.confirm(extending ? 'extend' : 'release')}
          >
            {actions.uncertain ? '다시 확인' : extending ? '연장' : '등록 해제'}
          </Button>
        )}
      </footer>
    </div>
  );
}
