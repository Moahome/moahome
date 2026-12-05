CREATE TABLE monthly_settlement_events (
    property_id uuid NOT NULL REFERENCES properties(id),
    month date NOT NULL CHECK (extract(day FROM month) = 1),
    revision integer NOT NULL CHECK (revision > 0),
    request_id uuid NOT NULL,
    action varchar(6) NOT NULL CHECK (action IN ('CLOSE', 'REOPEN')),
    actor_id uuid NOT NULL REFERENCES users(id),
    actor_name_encrypted text NOT NULL,
    acted_at timestamptz NOT NULL,
    reason_encrypted text,
    report_encrypted text,
    PRIMARY KEY (property_id, month, revision),
    UNIQUE (property_id, request_id),
    CHECK ((action = 'CLOSE' AND report_encrypted IS NOT NULL AND reason_encrypted IS NULL)
        OR (action = 'REOPEN' AND report_encrypted IS NULL AND reason_encrypted IS NOT NULL))
);

CREATE FUNCTION prevent_monthly_settlement_event_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Monthly settlement events are immutable' USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER monthly_settlement_events_immutable BEFORE UPDATE OR DELETE ON monthly_settlement_events
    FOR EACH ROW EXECUTE FUNCTION prevent_monthly_settlement_event_change();

CREATE FUNCTION latest_closed_settlement_month(target uuid) RETURNS date LANGUAGE sql STABLE SET search_path FROM CURRENT AS $$
    SELECT month FROM (
        SELECT DISTINCT ON (month) month, action
        FROM monthly_settlement_events WHERE property_id = target
        ORDER BY month DESC, revision DESC
    ) AS latest WHERE action = 'CLOSE' ORDER BY month DESC LIMIT 1;
$$;

-- 한 달의 정산은 이전 거래·기초 잔액을 누적합니다. 작성·수정·삭제의 이전 값과 새 값 중 더 이른 영향을 검사합니다.
CREATE FUNCTION monthly_settlement_affected_date(source_table text, item jsonb) RETURNS date LANGUAGE plpgsql STABLE SET search_path FROM CURRENT AS $$
DECLARE
    target uuid := (item->>'property_id')::uuid;
    affected date;
BEGIN
    CASE source_table
        WHEN 'charges', 'billing_additions' THEN
            SELECT make_date(billing_year, billing_month, 1) INTO affected FROM billing_periods
                WHERE property_id = target AND id = (item->>'billing_period_id')::uuid;
        WHEN 'charge_items' THEN
            SELECT make_date(b.billing_year, b.billing_month, 1) INTO affected FROM charges c
                JOIN billing_periods b ON b.property_id = c.property_id AND b.id = c.billing_period_id
                WHERE c.property_id = target AND c.id = (item->>'charge_id')::uuid;
        WHEN 'opening_balance_items', 'bank_opening_balances' THEN
            SELECT cutoff_date INTO affected FROM opening_balance_batches
                WHERE property_id = target AND id = (item->>'batch_id')::uuid;
            IF source_table = 'bank_opening_balances' AND item->>'batch_id' IS NULL THEN
                -- 독립 기초 잔액 새 버전은 이후 날짜를 써도 기존 기준을 대체해 과거 잔액을 역산할 수 있습니다.
                SELECT min(cutoff_date) INTO affected FROM bank_opening_balances
                    WHERE property_id = target AND bank_account_id = (item->>'bank_account_id')::uuid AND batch_id IS NULL;
            END IF;
            affected := least(affected, (item->>'cutoff_date')::date);
        WHEN 'income_allocations', 'external_settlement_links' THEN
            -- 늦게 들어온 미수금 회수는 실제 입금일에 반영합니다. 과거 지출의 월말 확정본은 그대로 보존합니다.
            SELECT payment_date INTO affected FROM payments
                WHERE property_id = target AND id = (item->>'payment_id')::uuid;
        WHEN 'expense_allocations', 'external_settlement_decisions' THEN
            SELECT e.expense_date INTO affected FROM expenses e WHERE e.property_id = target AND e.id = coalesce(
                (item->>'expense_id')::uuid, (SELECT a.expense_id FROM expense_allocations a
                    WHERE a.property_id = target AND a.id = (item->>'allocation_id')::uuid));
        WHEN 'expense_bank_links', 'accounting_transfer_matches', 'expense_accounting_reviews' THEN
            SELECT expense_date INTO affected FROM expenses WHERE property_id = target AND id = (item->>'expense_id')::uuid;
            affected := least(affected, (item->>'recognition_month')::date,
                (SELECT min(transaction_date) FROM bank_transactions WHERE property_id = target
                    AND id = (item->>'bank_transaction_id')::uuid),
                (SELECT min(payment_date) FROM payments WHERE property_id = target AND id = (item->>'payment_id')::uuid));
        WHEN 'revenue_accounting_reviews' THEN
            SELECT min(make_date(b.billing_year, b.billing_month, 1)) INTO affected FROM charge_items i
                JOIN charges c ON c.property_id = i.property_id AND c.id = i.charge_id
                JOIN billing_periods b ON b.property_id = c.property_id AND b.id = c.billing_period_id
                WHERE i.property_id = target AND i.source_template_item_id = (item->>'source_template_item_id')::uuid
                    AND c.status = 'ISSUED';
        WHEN 'bank_transfers', 'bank_transfer_postings', 'bank_transfer_allocations' THEN
            SELECT min(transaction_date) INTO affected FROM bank_transactions WHERE property_id = target AND id IN (
                (item->>'source_transaction_id')::uuid, (item->>'counterpart_transaction_id')::uuid,
                (item->>'outgoing_id')::uuid, (item->>'incoming_id')::uuid,
                (SELECT source_transaction_id FROM bank_transfer_postings WHERE property_id = target AND id = (item->>'transfer_id')::uuid),
                (SELECT counterpart_transaction_id FROM bank_transfer_postings WHERE property_id = target AND id = (item->>'transfer_id')::uuid));
            affected := least(affected, (item->>'manual_date')::date,
                (SELECT manual_date FROM bank_transfer_postings WHERE property_id = target AND id = (item->>'transfer_id')::uuid));
        ELSE
            RAISE EXCEPTION 'Unknown monthly settlement source table: %', source_table;
    END CASE;
    RETURN affected;
END;
$$;

CREATE FUNCTION guard_monthly_settlement_source() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE
    before_item jsonb := CASE WHEN TG_OP <> 'INSERT' THEN to_jsonb(OLD) END;
    after_item jsonb := CASE WHEN TG_OP <> 'DELETE' THEN to_jsonb(NEW) END;
    target uuid := CASE WHEN TG_TABLE_NAME = 'properties' THEN (after_item->>'id')::uuid
        ELSE coalesce((after_item->>'property_id')::uuid, (before_item->>'property_id')::uuid) END;
    closed_month date;
    affected date;
BEGIN
    -- 기존 업무 쓰기와 같은 관리대상 행을 잠급니다. 마감이 먼저 커밋됐다면 대기한 쓰기는 최신 마감 월을 읽습니다.
    IF TG_TABLE_NAME <> 'properties' THEN
        PERFORM 1 FROM properties WHERE id = target FOR UPDATE;
    END IF;
    closed_month := latest_closed_settlement_month(target);
    IF closed_month IS NOT NULL AND before_item IS DISTINCT FROM after_item THEN
        IF TG_NARGS = 0 THEN
            affected := least(monthly_settlement_affected_date(TG_TABLE_NAME, before_item),
                monthly_settlement_affected_date(TG_TABLE_NAME, after_item));
        ELSIF TG_ARGV[0] = 'checked_at' THEN
            affected := least(((before_item->>'checked_at')::timestamptz AT TIME ZONE 'Asia/Seoul')::date,
                ((after_item->>'checked_at')::timestamptz AT TIME ZONE 'Asia/Seoul')::date);
        ELSIF TG_ARGV[0] = 'management_start' THEN
            affected := least(OLD.balance_cutoff_date, NEW.balance_cutoff_date, OLD.first_billing_month, NEW.first_billing_month);
        ELSE
            affected := least((before_item->>TG_ARGV[0])::date, (after_item->>TG_ARGV[0])::date);
        END IF;
        IF affected < (closed_month + interval '1 month')::date THEN
            RAISE EXCEPTION 'Monthly settlement period locked' USING ERRCODE = '23514', CONSTRAINT = 'monthly_settlement_period_locked';
        END IF;
    END IF;
    IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;

-- 원천 날짜가 직접 저장된 경우와 부모 업무에서 날짜를 상속하는 경우를 함께 검사합니다.
CREATE TRIGGER settlement_guard BEFORE UPDATE OF balance_cutoff_date, first_billing_month ON properties
    FOR EACH ROW WHEN (OLD.balance_cutoff_date IS DISTINCT FROM NEW.balance_cutoff_date
        OR OLD.first_billing_month IS DISTINCT FROM NEW.first_billing_month)
    EXECUTE FUNCTION guard_monthly_settlement_source('management_start');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON bank_transactions FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('transaction_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON payments FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('payment_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON expenses FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('expense_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON billing_periods FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('billing_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON payment_refunds FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('refund_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON bank_balance_checks FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('checked_at');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON building_cash_openings FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('cutoff_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON opening_balance_batches FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('cutoff_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON payable_expenses FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('occurred_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON payable_settlements FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source('payment_date');
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON charges FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON charge_items FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON billing_additions FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON opening_balance_items FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON bank_opening_balances FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON income_allocations FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON expense_allocations FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON external_settlement_links FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON external_settlement_decisions FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON bank_transfers FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON bank_transfer_postings FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON bank_transfer_allocations FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON expense_bank_links FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON expense_accounting_reviews FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON revenue_accounting_reviews FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
CREATE TRIGGER settlement_guard BEFORE INSERT OR UPDATE OR DELETE ON accounting_transfer_matches FOR EACH ROW EXECUTE FUNCTION guard_monthly_settlement_source();
