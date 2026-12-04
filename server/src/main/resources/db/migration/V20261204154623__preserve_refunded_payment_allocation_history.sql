-- 납부 완료 입금의 일부 환급은 기존 충당을 취소하고 남은 금액을 다시 충당합니다.
-- 취소 이력을 삭제하거나 재활성하지 않도록 동일 쌍의 유일성은 ACTIVE 충당에만 적용합니다.
ALTER TABLE payment_allocations
 DROP CONSTRAINT payment_allocations_payment_id_charge_id_key;
CREATE UNIQUE INDEX payment_allocations_active_payment_charge_idx
 ON payment_allocations(payment_id, charge_id) WHERE status = 'ACTIVE';
