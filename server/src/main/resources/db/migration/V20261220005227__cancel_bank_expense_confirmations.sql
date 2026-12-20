-- 활성 출금 FK의 UNIQUE는 그대로 유지합니다. 취소 시 원본 FK를 감사용 컬럼으로 옮겨
-- 같은 출금을 다시 분류할 수 있게 하고 기존 삭제 감사와 유효 지출 조회 기준을 공유합니다.
ALTER TABLE expenses
 ADD COLUMN canceled_bank_transaction_id uuid,
 ADD CONSTRAINT expenses_canceled_bank_fk FOREIGN KEY(property_id,canceled_bank_transaction_id)
  REFERENCES bank_transactions(property_id,id),
 DROP CONSTRAINT expenses_source_check,
 ADD CONSTRAINT expenses_source_check CHECK (
  (source_type='BANK_IMPORT' AND rule_key IS NOT NULL AND (
    (bank_transaction_id IS NOT NULL AND canceled_bank_transaction_id IS NULL AND deleted_at IS NULL)
    OR (bank_transaction_id IS NULL AND canceled_bank_transaction_id IS NOT NULL AND deleted_at IS NOT NULL)))
  OR (source_type='MANUAL' AND rule_key IS NULL AND NOT save_as_rule AND canceled_bank_transaction_id IS NULL));
CREATE INDEX expenses_canceled_bank_idx ON expenses(property_id,canceled_bank_transaction_id)
 WHERE canceled_bank_transaction_id IS NOT NULL;

-- 수동 지출은 기존 연결·삭제 제한을 유지합니다. 은행 지출은 취소자·시각과 원본 참조만
-- 한 번 변경할 수 있고 삭제된 원본이나 이미 취소한 이력을 다시 변경할 수 없습니다.
CREATE OR REPLACE FUNCTION protect_expense_with_deletion() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF TG_OP='INSERT' THEN
  IF NEW.canceled_bank_transaction_id IS NOT NULL THEN
   RAISE EXCEPTION 'cannot insert canceled expense' USING ERRCODE='23514';
  END IF;
  RETURN NEW;
 END IF;
 IF TG_OP='UPDATE' AND OLD.source_type='BANK_IMPORT' AND OLD.deleted_at IS NULL
  AND NEW.canceled_bank_transaction_id=OLD.bank_transaction_id
  AND (to_jsonb(NEW)-ARRAY['bank_transaction_id','canceled_bank_transaction_id','deleted_at','deleted_by'])
    = (to_jsonb(OLD)-ARRAY['bank_transaction_id','canceled_bank_transaction_id','deleted_at','deleted_by'])
  AND EXISTS(SELECT 1 FROM bank_transactions WHERE id=OLD.bank_transaction_id AND deleted_at IS NULL) THEN
  RETURN NEW;
 END IF;
 IF TG_OP='DELETE' OR OLD.source_type<>'MANUAL'
  OR (to_jsonb(NEW)-'deleted_at'-'deleted_by'-'bank_transaction_id')
    IS DISTINCT FROM (to_jsonb(OLD)-'deleted_at'-'deleted_by'-'bank_transaction_id') THEN
  RAISE EXCEPTION 'confirmed expense is immutable' USING ERRCODE='23514';
 END IF;
 IF NEW.bank_transaction_id IS DISTINCT FROM OLD.bank_transaction_id THEN
  IF OLD.deleted_at IS NOT NULL OR NEW.deleted_at IS NOT NULL OR NEW.deleted_by IS NOT NULL
   OR (OLD.bank_transaction_id IS NOT NULL AND NEW.bank_transaction_id IS NOT NULL)
   OR (OLD.bank_transaction_id IS NOT NULL AND NOT EXISTS(
    SELECT 1 FROM bank_transactions WHERE id=OLD.bank_transaction_id AND deleted_at IS NOT NULL)) THEN
   RAISE EXCEPTION 'invalid manual expense bank transition' USING ERRCODE='23514';
  END IF;
  RETURN NEW;
 END IF;
 IF OLD.bank_transaction_id IS NOT NULL OR OLD.deleted_at IS NOT NULL
  OR NEW.deleted_at IS NULL OR NEW.deleted_by IS NULL THEN
  RAISE EXCEPTION 'confirmed expense is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;

CREATE TRIGGER expenses_cancel_insert_guard BEFORE INSERT ON expenses
 FOR EACH ROW WHEN (NEW.canceled_bank_transaction_id IS NOT NULL) EXECUTE FUNCTION protect_expense_with_deletion();

-- 취소 후에도 원본의 금액·날짜·통장과 기존 배분 검증을 유지합니다.
CREATE OR REPLACE FUNCTION validate_expense_allocation() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE selected_id uuid; item expenses%ROWTYPE; original bank_transactions%ROWTYPE;
 allocated numeric; ratios numeric; part_count integer; base_total numeric; remainder_amount numeric; adjusted_count integer;
BEGIN
 IF TG_TABLE_NAME='expenses' THEN selected_id=COALESCE(NEW.id,OLD.id);
 ELSE selected_id=COALESCE(NEW.expense_id,OLD.expense_id); END IF;
 SELECT * INTO item FROM expenses WHERE id=selected_id;
 IF NOT FOUND THEN RETURN NULL; END IF;
 IF item.source_type='BANK_IMPORT' THEN
  SELECT * INTO original FROM bank_transactions WHERE id=coalesce(item.bank_transaction_id,item.canceled_bank_transaction_id);
  IF NOT FOUND OR original.direction<>'EXPENSE' OR original.amount<>item.total_amount
   OR original.property_id<>item.property_id OR original.bank_account_id<>item.bank_account_id
   OR original.transaction_date<>item.expense_date THEN
   RAISE EXCEPTION 'invalid expense source' USING ERRCODE='23514';
  END IF;
  IF TG_TABLE_NAME='expenses' AND TG_OP='INSERT' AND original.deleted_at IS NOT NULL THEN
   RAISE EXCEPTION 'removed expense source' USING ERRCODE='23514';
  END IF;
 END IF;
 SELECT COALESCE(sum(allocated_amount),0),COALESCE(sum(percentage),0),count(*)
 INTO allocated,ratios,part_count FROM expense_allocations WHERE expense_id=selected_id;
 IF item.allocation_mode='PROPERTY' THEN
  IF part_count<>0 OR NOT EXISTS(SELECT 1 FROM properties WHERE id=item.property_id AND has_buildings=false) THEN
   RAISE EXCEPTION 'invalid property expense scope' USING ERRCODE='23514';
  END IF;
  RETURN NULL;
 END IF;
 IF part_count<1 OR part_count>100 OR allocated<>item.total_amount
  OR (item.allocation_mode='RATIO' AND ratios<>100) THEN
  RAISE EXCEPTION 'invalid expense allocation sum' USING ERRCODE='23514';
 END IF;
 -- 소수점 이하는 절사하고 남은 정수 원의 전액을 한 부담처에 더한 경우만 허용합니다.
 -- 합계만 맞추기 위한 임의 금액 이동·여러 부담처로의 나머지 분산은 커밋 시 거부합니다.
 IF item.allocation_mode='RATIO' THEN
  SELECT sum(trunc(item.total_amount*percentage/100)),
   count(*) FILTER(WHERE allocated_amount<>trunc(item.total_amount*percentage/100))
  INTO base_total,adjusted_count FROM expense_allocations WHERE expense_id=selected_id;
  remainder_amount=item.total_amount-base_total;
  IF (remainder_amount=0 AND adjusted_count<>0) OR (remainder_amount>0 AND adjusted_count<>1)
   OR EXISTS(SELECT 1 FROM expense_allocations WHERE expense_id=selected_id AND
    (percentage IS NULL OR allocated_amount NOT IN
     (trunc(item.total_amount*percentage/100),trunc(item.total_amount*percentage/100)+remainder_amount))) THEN
   RAISE EXCEPTION 'invalid expense ratio remainder' USING ERRCODE='23514';
  END IF;
 END IF;
 IF EXISTS(SELECT 1 FROM expense_allocations WHERE expense_id=selected_id AND
  ((item.allocation_mode<>'RATIO' AND percentage IS NOT NULL) OR
   (item.allocation_mode='EQUAL' AND allocated_amount*part_count<>item.total_amount))) THEN
  RAISE EXCEPTION 'invalid expense allocation percentage' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;

-- 원본의 날짜·통장을 바꿔 확정 지출의 귀속을 우회하지 못하게 하며 기존 선택 삭제 감사는 허용합니다.
CREATE OR REPLACE FUNCTION protect_expense_bank_source() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM expenses WHERE bank_transaction_id=OLD.id OR canceled_bank_transaction_id=OLD.id) AND
  (NEW.direction<>'EXPENSE' OR NEW.amount<>OLD.amount OR NEW.property_id<>OLD.property_id
   OR NEW.bank_account_id<>OLD.bank_account_id OR NEW.transaction_date<>OLD.transaction_date
   OR (NEW.deleted_at IS NOT NULL AND NEW.deleted_by IS NULL)) THEN
  RAISE EXCEPTION 'confirmed expense source is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
