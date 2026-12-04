-- 환급은 비용 전표가 아니라 실제 출금과 원입금의 연결입니다. 취소 이력을 남기며 원본을 보존합니다.
CREATE TABLE payment_refunds (
 id uuid PRIMARY KEY,
 property_id uuid NOT NULL REFERENCES properties(id),
 payment_id uuid NOT NULL REFERENCES payments(id),
 unit_id uuid NOT NULL REFERENCES units(id),
 building_id uuid REFERENCES buildings(id),
 bank_transaction_id uuid NOT NULL REFERENCES bank_transactions(id),
 bank_account_id uuid NOT NULL REFERENCES bank_accounts(id),
 refund_date date NOT NULL,
 amount numeric(15,0) NOT NULL CHECK(amount>0),
 status varchar(20) NOT NULL CHECK(status IN ('ACTIVE','CANCELED')),
 created_by uuid NOT NULL REFERENCES users(id),
 created_at timestamptz NOT NULL,
 canceled_by uuid REFERENCES users(id),
 canceled_at timestamptz,
 CHECK((status='ACTIVE' AND canceled_at IS NULL AND canceled_by IS NULL)
    OR (status='CANCELED' AND canceled_at IS NOT NULL AND canceled_by IS NOT NULL))
);
CREATE UNIQUE INDEX payment_refunds_active_bank_idx ON payment_refunds(bank_transaction_id) WHERE status='ACTIVE';
CREATE INDEX payment_refunds_property_idx ON payment_refunds(property_id,payment_id);

CREATE FUNCTION guard_payment_refund() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE p payments%ROWTYPE; b bank_transactions%ROWTYPE;
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'refund history is immutable' USING ERRCODE='23514'; END IF;
 PERFORM id FROM properties WHERE id=NEW.property_id FOR UPDATE;
 IF TG_OP='UPDATE' THEN
  IF (to_jsonb(NEW)-'status'-'canceled_at'-'canceled_by') IS DISTINCT FROM
     (to_jsonb(OLD)-'status'-'canceled_at'-'canceled_by')
     OR (OLD.status='CANCELED' AND NEW IS DISTINCT FROM OLD) THEN
   RAISE EXCEPTION 'refund history is immutable' USING ERRCODE='23514';
  END IF;
  RETURN NEW;
 END IF;
 SELECT * INTO p FROM payments WHERE id=NEW.payment_id FOR UPDATE;
 SELECT * INTO b FROM bank_transactions WHERE id=NEW.bank_transaction_id;
 IF p.id IS NULL OR b.id IS NULL OR p.property_id<>NEW.property_id OR b.property_id<>NEW.property_id
  OR p.status<>'CONFIRMED' OR p.receipt_type<>'HOUSEHOLD' OR p.deleted_at IS NOT NULL
  OR p.matched_unit_id IS DISTINCT FROM NEW.unit_id OR p.cash_building_id IS DISTINCT FROM NEW.building_id
  OR b.direction<>'EXPENSE' OR b.transfer_candidate OR b.deleted_at IS NOT NULL
  OR b.bank_account_id<>NEW.bank_account_id OR b.amount<>NEW.amount OR b.transaction_date<>NEW.refund_date
  OR NEW.refund_date<p.payment_date OR NEW.status<>'ACTIVE'
  OR EXISTS(SELECT 1 FROM expenses e WHERE e.bank_transaction_id=b.id)
  OR EXISTS(SELECT 1 FROM bank_transfers t WHERE t.canceled_at IS NULL AND b.id IN(t.outgoing_id,t.incoming_id))
  OR EXISTS(SELECT 1 FROM bank_transfer_postings t WHERE b.id IN(t.source_transaction_id,t.counterpart_transaction_id)) THEN
  RAISE EXCEPTION 'invalid payment refund source' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER payment_refund_check BEFORE INSERT OR UPDATE OR DELETE ON payment_refunds
 FOR EACH ROW EXECUTE FUNCTION guard_payment_refund();

-- 충당과 환급은 같은 원입금 예산을 공유합니다. 부모 잠금과 지연 검증으로 동시 초과 사용도 막습니다.
CREATE FUNCTION validate_payment_refund_budget() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE target uuid; original numeric; used numeric; returned numeric;
BEGIN
 target:=NEW.payment_id;
 SELECT amount INTO original FROM payments WHERE id=target FOR UPDATE;
 SELECT COALESCE(sum(allocated_amount),0) INTO used FROM payment_allocations WHERE payment_id=target AND status='ACTIVE';
 SELECT COALESCE(sum(amount),0) INTO returned FROM payment_refunds WHERE payment_id=target AND status='ACTIVE';
 IF used+returned>original THEN
  RAISE EXCEPTION 'payment refund exceeds unused amount' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER payment_refund_budget_check AFTER INSERT OR UPDATE ON payment_refunds
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_payment_refund_budget();
CREATE CONSTRAINT TRIGGER payment_allocation_refund_budget_check AFTER INSERT OR UPDATE ON payment_allocations
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION validate_payment_refund_budget();

CREATE FUNCTION guard_refunded_payment() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM payment_refunds WHERE payment_id=OLD.id AND status='ACTIVE') AND
  (NEW.status IS DISTINCT FROM OLD.status OR NEW.deleted_at IS DISTINCT FROM OLD.deleted_at
   OR NEW.matched_unit_id IS DISTINCT FROM OLD.matched_unit_id OR NEW.amount IS DISTINCT FROM OLD.amount
   OR NEW.cash_building_id IS DISTINCT FROM OLD.cash_building_id) THEN
  RAISE EXCEPTION 'cancel refund before changing original payment' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER refunded_payment_check BEFORE UPDATE ON payments FOR EACH ROW EXECUTE FUNCTION guard_refunded_payment();

CREATE FUNCTION guard_refund_bank_source() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF (NEW.deleted_at IS DISTINCT FROM OLD.deleted_at OR NEW.transfer_candidate IS DISTINCT FROM OLD.transfer_candidate)
  AND EXISTS(SELECT 1 FROM payment_refunds r JOIN payments p ON p.id=r.payment_id
   WHERE r.status='ACTIVE' AND (r.bank_transaction_id=OLD.id OR p.bank_transaction_id=OLD.id)) THEN
  RAISE EXCEPTION 'cancel refund before changing bank source' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER refund_bank_source_check BEFORE UPDATE ON bank_transactions FOR EACH ROW EXECUTE FUNCTION guard_refund_bank_source();

-- 다른 분류 API도 환급에 사용한 출금을 비용·이체로 중복 확정하지 못하게 합니다.
CREATE FUNCTION guard_refund_expense_overlap() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 PERFORM id FROM properties WHERE id=NEW.property_id FOR UPDATE;
 IF EXISTS(SELECT 1 FROM payment_refunds WHERE bank_transaction_id=NEW.bank_transaction_id AND status='ACTIVE') THEN
  RAISE EXCEPTION 'bank source already refunded' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER refund_expense_overlap_check BEFORE INSERT OR UPDATE ON expenses FOR EACH ROW EXECUTE FUNCTION guard_refund_expense_overlap();
CREATE FUNCTION guard_refund_transfer_overlap() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE source_id uuid; counterpart_id uuid;
BEGIN
 PERFORM id FROM properties WHERE id=NEW.property_id FOR UPDATE;
 IF TG_TABLE_NAME='bank_transfers' THEN source_id:=NEW.outgoing_id; counterpart_id:=NEW.incoming_id;
 ELSE source_id:=NEW.source_transaction_id; counterpart_id:=NEW.counterpart_transaction_id; END IF;
 IF EXISTS(SELECT 1 FROM payment_refunds WHERE status='ACTIVE' AND bank_transaction_id IN(source_id,counterpart_id)) THEN
  RAISE EXCEPTION 'bank source already refunded' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER refund_transfer_overlap_check BEFORE INSERT OR UPDATE ON bank_transfers FOR EACH ROW EXECUTE FUNCTION guard_refund_transfer_overlap();
CREATE TRIGGER refund_posting_overlap_check BEFORE INSERT OR UPDATE ON bank_transfer_postings FOR EACH ROW EXECUTE FUNCTION guard_refund_transfer_overlap();
