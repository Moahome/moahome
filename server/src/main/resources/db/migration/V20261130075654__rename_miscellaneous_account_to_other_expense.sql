-- 사용자 지정: 기본 비용 813의 명칭만 변경하고 계정 ID·코드·업무 연결·과거 명칭 이력은 보존합니다.
-- 이미 같은 이름의 다른 과목이 있다면 자동 병합·재분류하지 않고 전체 이관을 중단합니다.
DO $$
BEGIN
 IF EXISTS (
  SELECT 1 FROM accounting_accounts old_account
  JOIN accounting_accounts existing ON existing.property_id=old_account.property_id
   AND existing.report_group=old_account.report_group AND existing.name='기타비'
   AND existing.id<>old_account.id
  WHERE old_account.default_account AND old_account.code='813'
   AND old_account.report_group='OPERATING_EXPENSE' AND old_account.name='잡비'
 ) THEN
  RAISE EXCEPTION 'miscellaneous account rename conflicts with an existing account';
 END IF;
END $$;

-- 기본 과목의 일반 편집 금지는 유지하고 이 Migration의 명칭 변경에만 보호 트리거를 잠시 해제합니다.
-- 변경 이력 트리거는 유지해 이전 명칭과 새 revision을 함께 남깁니다. 시스템 이관의 변경자 참조는 기존 값을 유지합니다.
ALTER TABLE accounting_accounts DISABLE TRIGGER accounting_accounts_settings_guard;
UPDATE accounting_accounts
 SET name='기타비', revision=revision+1, changed_at=CURRENT_TIMESTAMP
 WHERE default_account AND code='813' AND report_group='OPERATING_EXPENSE' AND name='잡비';
ALTER TABLE accounting_accounts ENABLE TRIGGER accounting_accounts_settings_guard;
