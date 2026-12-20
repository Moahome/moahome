-- 이전 확정의 본문과 배분은 그대로 두고 수정본이 직전 확정을 참조합니다.
-- 기존 취소 후 수동 재분류는 수정으로 추정하지 않으며 최초 확정과 마찬가지로 NULL입니다.
ALTER TABLE expenses
 ADD COLUMN replaces_expense_id uuid,
 ADD CONSTRAINT expense_correction_previous_fk FOREIGN KEY (property_id, replaces_expense_id)
  REFERENCES expenses(property_id, id),
 ADD CONSTRAINT expense_correction_source_check CHECK (
  replaces_expense_id IS NULL OR (source_type = 'BANK_IMPORT' AND replaces_expense_id <> id));
CREATE UNIQUE INDEX expense_correction_previous_idx ON expenses(replaces_expense_id)
 WHERE replaces_expense_id IS NOT NULL;

-- 비활성화한 같은 은행 출금의 직전 확정만 이어받을 수 있습니다.
-- 이후 참조 변경은 기존 protect_expense_with_deletion이 다른 본문 변경과 함께 차단합니다.
CREATE FUNCTION validate_bank_expense_correction() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF NOT EXISTS (SELECT 1 FROM expenses old_expense
    WHERE old_expense.id = NEW.replaces_expense_id AND old_expense.property_id = NEW.property_id
      AND old_expense.canceled_bank_transaction_id = NEW.bank_transaction_id
      AND old_expense.deleted_by = NEW.confirmed_by) THEN
  RAISE EXCEPTION 'invalid expense correction source' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER expense_correction_guard BEFORE INSERT ON expenses
 FOR EACH ROW WHEN (NEW.replaces_expense_id IS NOT NULL) EXECUTE FUNCTION validate_bank_expense_correction();
