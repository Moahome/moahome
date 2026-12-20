# 통장 관리와 동별 비용 배분

상태: 2026-10-17 **입출금 업로드·선택 처리·수납 연결·지출 배분 구현**. 업무 기준은 [도메인 규칙](../domain/domainRules.md#통장-관리-페이지와-특수-배분-2026-10-17), 데이터는 [ERD](../domain/erd.md#94-공용-통장-거래-분류), 화면은 [Client 설계](../../client/docs/bankingManagement.md), 저장은 [Server 설계](../../server/docs/bankingManagement.md)를 따릅니다.

2026-10-23 후속 요청 중 **은행 코드별 업로드·신한은행 매핑 수정·입금 중복 보완을 구현**했습니다. 적용 범위는 아래 [구현 상태](#은행-코드별-업로드-구현-상태-2026-10-23)를 따릅니다. 수동 지출의 등록·배분·조회·감사 보존 삭제와 [은행 출금 연결](#수동-지출과-은행-출금-연결-2026-11-27)을 구현했습니다. [일반 지출 확정 취소](#일반-지출-확정-취소-2026-12-20)를 지원합니다. 별도 연결 해제·확정 지출 병합·수동 지출 취소는 후속 범위입니다. 은행별 지원·식별 기준은 이 계약의 구현 절을 따릅니다.

## 사용자 요청과 구현 범위

통장 관리 아래 통장 거래, 월별 수납 현황, 지출 내역을 제공합니다. 은행 거래내역만 업로드하며 기존 회계 원장 파일은 업로드 대상으로 사용하지 않습니다. 업로드는 별도 페이지, 거래 설정과 PC 상세는 공통 모달, 모바일 저장 거래 상세는 페이지로 처리합니다. 미리보기 목록에서 입금·출금 필터와 10/20/50개 페이지 이동에도 선택·입력은 유지합니다. 기존 수납의 청구 충당·선입금·취소·보류는 [입금 API](paymentApi.md)를 재사용합니다.

한 관리대상의 여러 공용 관리계좌를 사용하고 기본 납부계좌는 하나 지정합니다. 은행 원본은 거래당 한 건이며 지출 배분만으로 동별 실제 계좌나 동 간 정산을 생성하지 않습니다. 서로 다른 관리대상 간 배분은 허용하지 않습니다.

## 실제 처리 흐름

1. XLS·XLSX·UTF-8 CSV 파일을 서버에서 검증합니다. 한도는 5MB·5,000행입니다.
2. 계좌의 활성 원본 중복과 인계 기준일 이전을 제외해 미리보기를 반환합니다. 원장은 저장하지 않습니다.
3. 전체·입금·출금으로 필터링해 거래를 선택합니다. 입금은 자동 매칭·세대 직접 지정·기타 입금, 출금은 원본 내용으로 자동 입력한 지출명과 부담처를 확인합니다.
4. 선택 전체를 원본 파일로 재검증하고 한 트랜잭션에서 저장합니다. 실패하면 일부 수납·출금·지출도 남기지 않습니다.
5. 입금은 기존 수납에, 출금은 확정 지출·동별 부담액에 반영합니다. 가져오지 않은 거래는 재업로드에서 다시 선택할 수 있습니다.

미일치 입금은 확인 필요로 남고 상세 페이지에서 기존 수납 확인·보류·취소·연결 절차를 사용합니다. 새 API는 미분류 출금 수집도 지원하지만 현재 업로드 UI는 선택 출금의 분류·배분을 모두 검증한 뒤 처리합니다.

## 특수 배분

외부 부담금의 회계 계정은 **`102 미수금`**입니다. 확정한 외부 배분액은 우리 동의 비용에서 제외하고 해당 미수금에 자동 연결합니다. 기존 회수 입금 연결액은 미수금 감소이며 관리비수입·기타수익으로 중복 처리하지 않습니다. 계정·손익 응답은 [손익계산서 API](incomeStatementApi.md#손익-자료-조회)를 따르며 원본 지출·부담처·입금 연결을 재사용합니다.

506,000원 승강기 비용을 두 동에 균등 배분하면 각 253,000원입니다. 182,660원 전기료를 25%·25%·50%로 지정하면 45,665원·45,665원·91,330원입니다. 외부 부담처 이름과 비율은 관리자가 지정합니다. 25%씩만 입력해 남은 50%를 누락하면 확정할 수 없습니다.

균등 계산의 원 미만은 직접 금액 조정으로 해결합니다. 지출 비율의 원 미만은 `mode=RATIO`·기존 `percentage`를 유지하고 `allocations[].amount`에 확인한 원 단위 금액을 함께 보냅니다. 각 비율 금액을 절사한 뒤 남은 정수 원 전액을 명시한 한 곳에만 더해야 하며 다른 몫은 절사 금액 그대로입니다. 비율 100%·양수·합계를 Server와 DB가 함께 검증합니다. 나머지 선택이 없으면 `ALLOCATION_REMAINDER_REQUIRED`, 임의 재배분은 `EXPENSE_ALLOCATION_MISMATCH`로 거부합니다. 같은 요청 재시도는 조정된 금액·비율을 비교하고 다른 부담처로 바꾼 재시도는 기존 `BANK_REQUEST_CONFLICT`입니다. 2026-11-20 후속 요청으로 기타 입금의 비율 절사 나머지도 동일한 원 단위 금액·비율 검증을 사용합니다. 현재 한 출금에는 지출명 하나를 저장합니다. 별도 비용 항목 입력은 받지 않으며 여러 비용 항목 분할은 후속 설계입니다.

규칙 저장은 별도 전역 규칙 관리 기능이 아니라 확정 지출의 배분 스냅샷을 재사용하는 구현입니다. 같은 계좌·내용의 가장 최근 저장 규칙을 다음 미리보기에 제안합니다. 내용 앞의 1~2자리 월 숫자와 선택 `월`·공백을 제외해 반복 월을 대조합니다. 이는 제안만 하며 관리자가 검토하고 선택 처리합니다. 직접 금액 규칙은 이전 금액을 제안하므로 출금액이 달라졌다면 조정해야 합니다.

## API 계약

모든 경로는 `/api/properties/{propertyId}/banking` 아래이며 Bearer 인증·ADMIN / MANAGER 권한을 확인하고 `Cache-Control: no-store`를 반환합니다. 요청 원문은 오류에 포함하지 않습니다.

| 메서드·경로 | 요청 | 응답 |
| --- | --- | --- |
| GET `/workspace` | 없음 | `propertyId, asOf, buildings, units, rows, rules, expenseRevisions` |
| POST `/import/preview` | multipart `file` | `propertyId, rows, duplicateCount, beforeCutoffCount` |
| POST `/import` | multipart `file`, JSON part `selection` | 최신 Workspace |
| POST `/transactions/{id}/expense` | JSON Expense | 최신 Workspace |
| POST `/expenses/{expenseId}/cancel` | 없음 | 최신 Workspace |

`selection`은 `{ rows: [{ id, unitId?, incomeCategory?, incomeNote?, expense? }] }`입니다. `id`는 파일 미리보기 거래 키에서 파생한 선택 ID이며 저장된 원본 UUID와 다릅니다. 선택은 1~5,000개, 중복 ID·다른 파일 ID·인계 이전·입금에 지출 설정·출금에 입금 설정은 거부합니다. `unitId`와 `incomeCategory`를 동시에 지정하지 않습니다. 금액·일시는 요청값을 받지 않고 파일을 다시 읽습니다.

Expense는 `{ category, note?, mode, saveAsRule, allocations, expenseRevision? }`, mode는 `EQUAL / RATIO / AMOUNT`입니다. allocations는 `{ buildingId?, label?, amount?, percentage? }` 1~100개입니다. 실제 동은 같은 관리대상의 활성 동만 허용하고 표시명은 서버가 조회합니다. 외부·공통은 buildingId 없이 label을 입력합니다. `category`는 화면의 지출명 값이며 기존 API 키를 유지합니다. Client는 은행 원본 내용으로 초기화하고 관리자가 변경할 수 있습니다. category·label은 100자, note는 선택 500자입니다. 금액은 원 단위 숫자 문자열, percentage는 소수점 둘째 자리까지입니다. 불필요한 선택 문자열의 공백은 미입력으로 정리합니다.

은행 원본의 Workspace.rows는 원본 UUID·계좌·날짜·선택 시간·지출명·메모·양수 금액·선택 거래 후 잔액·INCOME/EXPENSE·수납 ID·표시 상태·세대/항목 표시·선택 지출 배분입니다. 규칙에는 계좌·내용 HMAC 키·지출명·배분 방식·당시 배분을 반환합니다. 원본 일시와 금액을 편집하는 API는 없습니다.

주요 오류: `INVALID_BANK_FILE / INVALID_BANK_HEADER / INVALID_BANK_ROW / BANK_ROW_LIMIT / EMPTY_BANK_FILE / INVALID_BANK_SELECTION / INVALID_EXPENSE_TARGET / INVALID_EXPENSE_ALLOCATION / EXPENSE_ALLOCATION_MISMATCH / ALLOCATION_REMAINDER_REQUIRED / BANK_REQUEST_CONFLICT / BANK_TRANSACTION_NOT_FOUND`. 형식 오류는 400, 없는 거래는 404, 업무 충돌은 409이며 권한·DB 오류는 기존 보호된 오류 계약을 재사용합니다. 수납 오류는 [기존 계약](paymentApi.md)을 따릅니다.

## 일반 지출 수정 (2026-12-20)

- `POST /api/properties/{propertyId}/banking/expenses/{expenseId}/edit`은 [수정 대상과 권한](../domain/domainRules.md#일반-지출-수정-2026-12-20)에 따라 현재 `rows[].expense.id`의 확정본을 교체합니다. `previousAccountCode`에는 편집 시작 당시 표시된 계정 코드 또는 미지정이면 null을 전달합니다. `expense`에는 확정과 같은 category, note, accountCode, mode, allocations, saveAsRule을 보냅니다. 통장·출금액·거래일시는 수정 입력으로 받지 않습니다.
- 성공하면 200과 최신 Workspace를 반환합니다. 원본 `row.id`는 같고 `status`는 CONFIRMED로 유지되며 `expense.id`가 바뀝니다. 출금의 `expenseRevisions`도 1 증가합니다.
- 중복 판정은 수정 전 지출 ID로 합니다. 응답 유실 시 동일 본문으로 재시도하거나 Workspace에서 같은 원본의 현재 지출을 조회합니다. 같은 사용자가 같은 내용으로 이미 수정했고 그 수정본이 유효하면 최신 결과를 반환합니다. 다른 본문은 `409 BANK_REQUEST_CONFLICT`, 이미 취소·재수정되었거나 현재 과목이 바뀌었으면 `409 EXPENSE_REVISION_CONFLICT`로 거부합니다.
- `409 EXPENSE_RECOVERY_LINKED`는 회수 연결, `409 EXPENSE_SETTLEMENT_EXCLUDED`는 정산 제외 중인 부담처입니다. 기존 확정의 과목·배분 검증 및 아래 취소의 원본·권한·마감·지급·이체 제한을 적용합니다.

## 일반 지출 확정 취소 (2026-12-20)

- `POST /api/properties/{propertyId}/banking/expenses/{expenseId}/cancel`은 [일반 지출 확정 취소 기준](../domain/domainRules.md#일반-지출-확정-취소-2026-12-20)에 따라 `rows[].expense.id` 한 건 전체를 취소합니다. 원본의 `row.id`는 유지하고 `status=PENDING`, `expense=null`로 돌려줍니다. 취소한 지출의 규칙 제안과 외부 회수 연결은 유효 집계에서 제외하고 회수 입금의 사용 가능액을 복원합니다.
- 중복 요청은 같은 확정 지출 ID로 판정합니다. 응답 유실 시 같은 경로로 재시도하거나 `GET /workspace`에서 원본의 상태와 지출 ID를 확인합니다. 이미 취소한 ID는 최신 Workspace를 반환합니다. 그 사이 재확정한 지출은 새 ID를 가지며 이전 취소의 영향을 받지 않습니다.
- Workspace의 `expenseRevisions`는 미삭제 출금 원본 UUID별 누적 취소·수정 횟수입니다. 항목이 없으면 0입니다. 출금 재확정 시 조회한 값을 `expenseRevision`으로 보냅니다. 생략은 0으로 처리하고 이전 확정·업로드의 지연 재전송은 `409 EXPENSE_REVISION_CONFLICT`로 거부합니다.
- 다른 대상·없는 지출은 `404 EXPENSE_NOT_FOUND`, 삭제된 원본은 `404 BANK_TRANSACTION_NOT_FOUND`입니다. 수동 지출은 연결 여부와 관계없이 `409 EXPENSE_CANCEL_NOT_ALLOWED`입니다. 미지급금 지급 연결·회계 이체 연결·월 마감은 각각 `409 EXPENSE_PAYABLE_LINKED`, `409 BANK_TRANSFER_CANCEL_REQUIRED`, `409 SETTLEMENT_PERIOD_LOCKED`로 거부합니다.

## 조회와 구현 한계

통장 거래 합계는 조회 월·통장·검색·처리 상태 범위의 은행 원본과 취소되지 않은 수동 입출금을 방향별로 집계하며 방향 탭·페이지 이동은 합계를 바꾸지 않습니다. 취소 이력 행은 추가 합산하지 않고 은행에 연결된 수동 입금은 원본 한 건만 반영합니다. 미리보기는 파일 전체 기간입니다. 지출 내역은 각 동의 실제 부담액만 표시합니다. 전체 동에서는 각 관리 동의 부담액을 거래별로 합친 지출액 한 열로 표시하고, 특정 동에서는 그 동의 부담액을 표시합니다. 합계도 같은 범위로 계산합니다. 외부 부담액과 원본 출금 전액은 지출 표·합계에 포함하지 않습니다. 은행 원본과 배분액을 합쳐 중복 집계하지 않습니다. 최근 은행 확인 잔액은 가져온 원본 중 잔액이 있는 최근 거래와 기준시각이며 실시간 잔액이 아닙니다. 파일 상단 조회 당시 잔액을 기간 말 잔액으로 사용하지 않습니다.

기존 저장 입금의 날짜·정규화 입금자·금액 중복 키는 보존하며 신규 입금 식별은 아래 2026-10-23 구현을 따릅니다. 출금은 방향 접두어와 선택 시간·잔액을 포함합니다. 동일 조건의 입금·출금은 충돌하지 않습니다. 시간·잔액 유무가 다른 양식을 섞은 출금 중복 대사와 은행 정정 거래는 후속 범위입니다.

기타 입금은 세대 수납과 분리합니다. 동별 보유금·외부 회수는 아래 후속 API를 사용합니다. 일반 환불 원거래 연결·회계전표는 후속 범위입니다. 확정 지출의 직접 덮어쓰기는 지원하지 않습니다. 잘못 가져온 거래는 아래 선택 삭제 후 재등록할 수 있습니다. 기존 `/payments/*` 주소는 호환용으로 유지하고 사이드바에는 통장 관리만 표시합니다.

## 동별 잔고·외부 회수 API

2026-10-17 구현. 업무 기준은 [동별 잔고 확정 정책](../domain/domainRules.md#동별-잔고외부-부담금-정산-2026-10-17-후속-확정), 테이블은 [ERD](../domain/erd.md#95-building_cash_openings)를 참조합니다. 기존 ADMIN / MANAGER 권한·관리대상 잠금과 전체 공용 관리계좌를 사용하며 응답은 `Cache-Control: no-store`입니다.

| 메서드 | `/api/properties/{propertyId}/banking/balances` 아래 경로 | 요청 |
| --- | --- | --- |
| GET | `?month=YYYY-MM&startMonth=YYYY-MM&accountId=UUID` | 종료 월·선택 시작 월·선택 통장. startMonth 생략은 month와 같은 한 달. accountId 생략은 전체 |
| GET | `/buildings/{buildingId}/current` | 한국 날짜 기준 해당 동의 현재 보유금 조회. 같은 공용 통장 범위를 합산 |
| POST | `/openings` | `{ accountId, cutoffDate, buildings: [{ buildingId, amount }] }` |
| POST | `/openings/corrections` | `{ id, accountId, cutoffDate, buildings: [{ buildingId, amount, revision }] }` |
| POST | `/income-assignments` | `{ paymentId, buildingId }` |
| POST | `/settlement-decisions` | `{ id, allocationId, excluded, revision }` (정산 제외·복원) |
| POST | `/settlements` | `{ id, allocationId, paymentId, amount }` |

변경 성공은 `{ saved: true }`를 반환하며 클라이언트는 같은 관리대상의 잔고 조회를 갱신합니다. 금액은 원 단위 숫자 문자열입니다. 조회 응답은 `{ propertyId, month, startMonth, accountId, cutoffDate, bankBalance, bankAsOf, buildings, entries, externals, incomes, pending, accounts, legacyOpening }`입니다. accountId는 전체 조회일 때 null입니다. cutoffDate는 조회 범위의 기준일이 하나로 같을 때만 반환하고, 여러 통장의 서로 다른 기준일은 각 통장별 계산에 사용합니다. legacyOpening은 통장 귀속이 미정인 기존 확정값이 있을 때 `{cutoffDate,buildings:[{buildingId,amount}]}`로 반환합니다. 이 참고값은 선택 통장의 확정 잔고로 자동 합산하지 않습니다.

- buildings: `{ id, label, active, startBalance, income, expense, balance, status, openingBalance, openingRevision }`. openingRevision은 최초 0이며 정정 시 증가합니다. status는 `READY / OPENING_REQUIRED`, 시작값 미설정 잔고만 null입니다. openingBalance는 저장된 기준일 마감 잔고이며 조회 월 기초 잔고와 구분합니다. 기준일 이전 월은 확인된 입출금을 역산합니다. 비활성 동도 보유금·거래 이력이 있으면 반환합니다.
- entries: `{ id, accountId, buildingId, date, time, label, income, expense, paymentId }`. 입금의 paymentId는 기존 입금 처리 상세를 열 때 사용하며 출금은 null입니다. 원본 ID와 동별 실제 금액이며 시작 월 첫날~종료 월 말일의 거래를 반환합니다. 역산용 기준일까지의 다른 월 거래는 서버 계산에만 사용합니다.
- externals: `{ id, label, expenseName, date, amount, received, remaining, recoveries, excluded, decisionRevision }`. excluded는 정산 대상 제외 상태이며 미회수 합계는 제외한 행을 빼고 계산합니다. decisionRevision은 처음 0이며 제외·복원마다 증가합니다. id는 외부 expense allocation ID이며 recoveries는 `{ id, paymentId, date, payer, amount }`입니다. 기준일 이후 부담액과 조회 월 말까지 유효한 실제 입금 연결만 집계합니다. 이 누적 응답은 과거 부담금 회수 검증에도 사용합니다. 2026-11-03 사용자 요청에 따라 Client의 목록·미회수 합계는 응답 중 지출일이 선택한 startMonth~month에 속한 행만 표시하며, 서버의 회수액·남은 금액 계산과 저장 이력은 유지합니다.
- incomes: `{ id, transactionId, date, payer, amount, available, kind, linkedBuildingId, linkedUnitLabel }`. 연결 동·세대는 현재 연결 세대의 확인용 단서이며 과거 귀속을 확정한 값이 아닙니다. 세대 연결·동 정보가 없어 자동 반영할 수 없는 기존 HOUSEHOLD 수납과 외부 연결 후보 OTHER 입금입니다. 세대가 연결된 확정 HOUSEHOLD 은행 입금은 동 귀속을 자동 기록하고 이 목록에서는 제외합니다. 외부 회수는 명시적인 실제 입금 연결을 사용합니다.
- pending: `{ id, date, label, direction, amount }`. 아직 확정되지 않은 은행 거래입니다. 역산 시에는 조회 월 초부터 기준일까지, 이후 월에는 기준일 다음 날부터 조회 월 말까지의 미확정 거래를 함께 확인합니다.

마지막 원본에 잔고가 없거나 같은 날짜의 거래 순서를 정할 수 없으면 이전 잔고를 월말 잔고로 대체하지 않고 bankBalance=null과 확인 안내를 반환합니다. 시각 없는 여러 거래와 같은 일시의 서로 다른 잔고가 이에 해당합니다. 잔고 없음은 0원이 아닙니다.

동별 현재 보유금 응답은 `{ propertyId, buildingId, asOf: YYYY-MM-DD, balance: 원 단위 부호 있는 문자열|null }`입니다. 월별 조회와 같은 동 귀속과 시작 잔고를 사용해 `asOf` 당일까지 계산합니다. 동별 보유금을 계산할 근거가 없으면 null입니다. 손익 기간을 바꾸더라도 다운로드에서 사용하는 현재 보유금의 기준일은 이 응답을 따릅니다.

추가 업무 오류: `INVALID_CASH_OPENING`, `INVALID_CASH_OPENING_DATE`, `CASH_OPENING_CONFLICT`, `CASH_ASSIGNMENT_CONFLICT`, `INVALID_EXTERNAL_SETTLEMENT`, `EXTERNAL_SETTLEMENT_EXCEEDED`, `EXTERNAL_SETTLEMENT_CONFLICT`. 입력 오류는 400, 상태·한도 충돌은 409이며 권한은 기존 오류를 사용합니다.

정산 제외·복원은 같은 ADMIN / MANAGER 권한·관리대상 잠금을 사용합니다. 원본 거래·지출·회수액은 변경하지 않고 새 결정 이력을 남깁니다. 요청 UUID 재시도는 같은 결과를 반환하며 다른 내용 재사용·이전 revision 변경은 `EXTERNAL_SETTLEMENT_DECISION_CONFLICT`(409)입니다. 제외 상태의 신규 회수 연결은 `EXTERNAL_SETTLEMENT_EXCLUDED`(409)입니다. 복원 이후에도 과거 요청 재시도는 현재 상태를 되돌리지 않습니다.

기준일·마감 잔고 정정은 선택 통장에 등록된 모든 동(보관 동 포함)의 값과 기대 revision을 함께 받습니다. 다른 통장의 동별 값은 변경하지 않습니다. 기준일은 오늘 이전도 허용하고 세대 미납·선납 인계 기준일과 분리합니다. 변경 전후 값·수정자를 보존하며 통장·수납·지출 원본은 바꾸지 않습니다. 오래된 버전·다른 내용의 UUID 재사용은 `CASH_OPENING_CONFLICT`(409), 동 누락·중복은 `INVALID_CASH_OPENING`(400)입니다. 같은 UUID 재시도는 이후 다른 정정이 있어도 과거 값을 다시 적용하지 않습니다.

## 통장 거래 선택 삭제·기타 입금 배분 API

- `POST /api/properties/{propertyId}/banking/transactions/delete`: `{transactionIds: UUID[]}`. 1~5,000개, ADMIN / MANAGER 업무이며 전체 소속 검증 후 원자적으로 처리합니다. 연결 수납·충당을 취소하고 원본은 소프트 삭제합니다. 응답은 최신 Workspace이며 `Cache-Control: no-store`입니다. 이미 삭제한 ID 재요청은 무효과이며 재등록한 새 ID에 영향을 주지 않습니다. 다른 관리대상·없는 ID는 `BANK_TRANSACTION_NOT_FOUND`로 전체 거부합니다.
- `POST /api/properties/{propertyId}/banking/transactions/{id}/income-allocation`: 지출 배분과 같은 `{category, note?, mode, saveAsRule:false, allocations:[{buildingId,label?,amount?,percentage?}]}` 구조입니다. 실제 항목명·메모는 확정 기타 입금의 값을 유지하고 이 API는 배분만 저장합니다. `EQUAL`, `RATIO`, `AMOUNT`를 지원하며 관리 동 또는 `buildingId:null`인 외부 동을 명시하고 전액 합계를 검증합니다. 외부 동은 1~100자의 `label`이 필수입니다. 같은 확정 배분 재시도는 한 번만 반영하고 다른 값은 `BANK_REQUEST_CONFLICT`로 거부합니다.
- 업로드 Selection에 선택 필드 `incomeAllocation`을 추가합니다. 이 필드를 보내면 `incomeCategory`가 필요하며 `unitId`·`expense`와 함께 보낼 수 없습니다. 수납 확정·배분 저장은 한 트랜잭션이므로 배분 실패 시 입금 원본까지 롤백합니다.
- Workspace 거래에 `receiptType`과 `incomeAllocation`을 추가합니다. `incomeAllocation`은 기존 Expense 응답과 같은 구조이며 ID는 수납 ID, `saveAsRule`은 false입니다. 세대 입금·미배분 기타 입금은 null입니다. 동별 잔고 Entry에는 배분된 동마다 해당 몫의 income을 표시하되 실제 은행 잔액과 기타 입금 전체 합계는 복제하지 않습니다.
- `OTHER_INCOME_REQUIRED`: 확정 기타 입금이 아님. `INCOME_ALREADY_SETTLED`: 외부 회수에 이미 사용한 입금. 대상·금액·비율 검증은 기존 배분 오류를 재사용합니다. 내부 동 몫은 외부 정산에 사용할 수 없습니다. 외부 몫은 아래 계약에 따라 기존 정산의 사용 가능 입금으로 제공합니다. 삭제한 출금의 기존 회수 연결은 보관하되 활성 회수 집계에서 제외하여 연결 입금의 사용 가능액을 복원합니다.

2026-10-18 후속 요청으로 잔고 응답의 각 `externals`에 원본 출금 `transactionId`와 전체 출금액 `transactionAmount`를 제공합니다. 외부 부담금 상세의 잘못 등록된 거래 삭제는 위 `/banking/transactions/delete`에 해당 원본 ID를 보내며 별도 삭제 API나 DB 구조를 추가하지 않습니다. 외부 부담액만 제거하거나 확정 배분 금액을 변경하지 않고, 원본 삭제에 따라 해당 출금의 동별 지출·외부 정산을 모두 유효 계산에서 제외합니다. 권한·원자성·재시도·이력 보존은 기존 선택 삭제 계약을 따릅니다.

### 외부 동 몫·비율 잔액·기존 정산 연결 (2026-11-20)

- 업로드·수동 SHARED·저장 입금의 배분은 같은 계약을 사용합니다. 외부 몫은 `buildingId:null,label`로 저장하고 관리 동별 Entry·잔고·수익에서 제외합니다. 실제 통장 입금은 전액 한 번만 반영합니다.
- 비율 합계는 100%입니다. 각 몫을 절사한 뒤 선택한 한 곳의 `amount`에만 남은 정수 원을 더하고 기존 `percentage`·`mode=RATIO`를 유지합니다. 명시한 나머지가 없으면 `ALLOCATION_REMAINDER_REQUIRED`, 임의 재배분·합계 불일치는 기존 배분 오류입니다.
- 잔고 Workspace의 `incomes`에 `kind:EXTERNAL`을 추가합니다. 이 행의 `id`는 외부 입금 배분 UUID, `paymentId`는 원 수납 UUID, `amount`는 외부 몫, `available`은 조회 기말까지 유효 지출과 연결하고 남은 금액입니다. 조회 시작 월 이전에 입금한 미사용 보관금도 통장 기준일 이후의 유효 원본이면 다음 달로 이어서 제공합니다. 동일 통장·기준일 이후의 자료를 사용하며 기초 외부 자금이 미확인인 경우 과거 입금을 미사용 전액으로 추정하지 않습니다. 기존 HOUSEHOLD·OTHER 행의 ID 의미는 유지합니다.
- 기존 `POST .../banking/balances/settlements`의 `{id,allocationId,paymentId,amount}`에 선택 `incomeAllocationId`를 추가합니다. 혼합 입금 연결은 외부 몫의 UUID를 반드시 지정합니다. 같은 관리대상·통장의 확정 외부 지출에만 연결하며 내부 동 몫·다른 수납의 배분·초과 사용은 거부합니다. 지급 전 받은 돈도 지출 발생 후 명시적으로 연결할 수 있습니다.
- 연결 후 외부 보관 잔액과 지출 미회수액이 같은 금액만큼 줄어듭니다. 기존 회수 입금 연결 흐름을 재사용하며 이름으로 자동 상계하지 않습니다. 입금·지출 원본을 복제하거나 관리 동 잔고를 늘리지 않습니다.
- 재시도는 같은 `id`와 제출 본문을 유지합니다. 동일 ID의 배분 ID·수납·외부 몫·금액 변경은 `EXTERNAL_SETTLEMENT_CONFLICT`입니다. 관리대상 잠금과 DB 지연 한도 제약으로 동시 요청을 직렬화합니다. 응답 유실에는 최신 잔고의 연결 기록·보관 잔액을 조회하거나 동일 요청으로 확인하며 새 ID로 무조건 재전송하지 않습니다.
- 입금 취소·원본 삭제는 보관금과 유효 정산에서 함께 제외합니다. 출금 삭제는 사용액을 되돌리며 연결 이력은 보존합니다. 보관금 사용액은 원래 수익에서 제외한 외부 몫이므로 내부 수익에서 다시 빼지 않습니다.

## 기존 관리계좌 정보 정정 API

2026-10-18 구현. [기존 관리계좌 정정 정책](../domain/domainRules.md#기존-관리계좌-정보-정정-2026-10-18)을 따릅니다. ADMIN / MANAGER 업무이며 응답은 `Cache-Control: no-store`입니다.

- `GET /api/properties/{propertyId}/banking/account`: 현재 활성 공용 기본 계좌를 `{propertyId,accountId,updatedAt,bankCode,bankName,accountNumber,holderName}`으로 반환합니다. 계좌번호 원문은 권한 확인 뒤 복호화하며 로그·오류에 포함하지 않습니다.
- `PUT /api/properties/{propertyId}/banking/account`: `{accountId,updatedAt,bankCode,bankName,accountNumber,holderName}`을 보내고 같은 조회 응답 형식으로 정정 결과를 받습니다. 은행 코드 1~20자, 은행명·예금주 1~50자, 번호는 ASCII 공백·하이픈을 정리한 숫자 4~50자리이며 앞자리 0을 보존합니다.
- 계좌 ID·수정 시각이 달라진 요청은 `BANK_ACCOUNT_CONFLICT`(409), 같은 관리대상의 다른 미삭제 계좌와 은행 코드·번호가 중복되면 `BANK_ACCOUNT_DUPLICATE`(409), 활성 공용 기본 계좌가 정확히 하나가 아니면 `PAYMENT_ACCOUNT_UNAVAILABLE`(409)입니다. 같은 값의 재시도는 저장된 결과를 반환합니다. 입력·인증·권한·저장소 오류는 기존 보호된 오류 계약을 재사용합니다.
- ID·사용기간·기본 계좌 지정과 기존 거래·수납·지출·잔고를 변경하지 않습니다. 이 호환 API는 기본 지정 전환·통장 추가를 처리하지 않습니다. 후속 다중 통장 API는 아래를 따릅니다.


### 통장 거래·수동 수납 혼합 선택 삭제 (2026-10-18)

사용자 요청으로 기존 `/transactions/delete`의 요청을 `{transactionIds: UUID[], paymentIds?: UUID[], manualExpenseIds?: UUID[]}`로 확장했습니다. 은행 원본 ID는 최대 5,000개, 은행에 연결되지 않은 MANUAL 수납 ID와 수동 지출 ID는 각각 최대 1,000개이며 한쪽 배열은 비워도 되지만 전체 빈 선택은 거부합니다. 이전 transactionIds만 보내는 요청도 유지합니다. 소속·수동 출처·은행 미연결·삭제 가능 상태를 검증하고 같은 관리대상 잠금·트랜잭션에서 모두 처리하므로 하나라도 실패하면 전체 롤백합니다.

수동 PENDING·ON_HOLD·CONFIRMED·CANCELED를 모두 선택 삭제할 수 있습니다. 확정 수동 수납은 별도 선행 취소 없이 서버가 같은 트랜잭션에서 수납·충당을 취소한 뒤 소프트 삭제하고 누적 충당·선입금을 다시 계산합니다. 취소 상태·사유·충당·감사 이력은 보존하고 삭제 이벤트는 같은 선택 재시도에 한 번만 남깁니다. 은행 취소 이력을 임의의 수동 ID로 삭제하거나 다른 관리대상 수납을 삭제할 수 없습니다. 은행 원본 삭제의 기존 취소·재가져오기 정책은 유지합니다.


## 다중 통장·내부 이체 API (2026-10-18)

[다중 통장 정책](../domain/domainRules.md#다중-통장-운영-2026-10-18)을 구현합니다. 모든 변경은 ADMIN / MANAGER·같은 관리대상 잠금을 사용하며 응답은 `Cache-Control: no-store`입니다.

| 경로 | 요청·응답 |
| --- | --- |
| GET `/api/properties/{propertyId}/banking/account/list` | 계좌 목록. 기존 계좌 응답에 `alias, isPrimary, status` 추가. 권한 확인 뒤 원문 조회 |
| POST `/api/properties/{propertyId}/banking/account/save` | `{accountId,updatedAt?,bankCode,bankName,accountNumber,holderName,alias?,isPrimary,primaryAccountId}` → 계좌 응답 |
| POST `/api/properties/{propertyId}/banking/account/{id}/close` | `{updatedAt}` → 종료한 계좌 응답 |
| POST `/api/properties/{propertyId}/banking/transfers/from-transaction` | `{id,transactionId,counterpartAccountId}` → 최신 Workspace. 기존 은행 원본 한 건에서 양쪽 장부 반영 |
| POST `/api/properties/{propertyId}/banking/transfers` | `{id,outgoingId,incomingId}` → 최신 Workspace |
| POST `/api/properties/{propertyId}/banking/transfers/{id}/cancel` | 본문 없음 → 최신 Workspace |

추가의 accountId는 클라이언트 UUID이며 같은 내용 재시도는 중복 생성하지 않습니다. 기존 계좌 정정에는 updatedAt이 필요하고 primaryAccountId는 조회 당시 기본 계좌 ID입니다. 기본 전환·정정 충돌은 `BANK_ACCOUNT_CONFLICT`, 번호 중복은 `BANK_ACCOUNT_DUPLICATE`, 기본 계좌 종료·해제는 `BANK_ACCOUNT_PRIMARY_REQUIRED`, 종료 계좌 정정은 `BANK_ACCOUNT_CLOSED`(모두 409)입니다. 별칭은 선택 100자이며 공백은 null로 정리합니다.

Workspace에 `accounts:[{id,bankName,last4,alias,isPrimary,status}]`를 추가합니다. 원문 번호·예금주 없이 통장 선택에 사용합니다. 종료 계좌는 아래 사용 종료 통장 조회 계약에 따라 표시 기간을 제한합니다. 거래의 `accountId`는 실제 통장입니다. 미리보기 multipart의 선택 accountId와 Import.selection의 선택 accountId로 사용 중인 같은 대상 통장을 지정합니다. 생략한 기존 호출은 기본 계좌를 사용합니다. 미리보기 선택 ID는 파일 키에서 파생하므로 통장 전환 시 미리보기를 폐기하고 다시 검증합니다. 원본 중복은 기존 `(bank_account_id,deduplication_key)` 기준을 유지합니다.

`POST /payments/manual` 요청에 선택 accountId를 추가합니다. 명시한 통장이 종료·다른 대상이면 거부하고, 같은 UUID 재시도에서도 통장 일치를 검사합니다. 기존 생략 호출은 기본 계좌를 사용합니다. 수납 Workspace.accounts에 isPrimary·status를 추가합니다.

기존 호환 계약에서 `Selection.transfer:true`만 보낸 요청은 세대·기타 입금·지출·공동 입금 배분 설정과 함께 보낼 수 없습니다. 이 경우 원본만 저장하며 거래에 `transferCandidate:true`, 상태 `TRANSFER_PENDING`을 반환합니다. 연결하면 `transferId`와 `TRANSFER` 상태를 반환하고 연결 해제하면 대기로 돌아갑니다. 양쪽 원본의 동일 대상·다른 통장·반대 방향·같은 양수 금액을 검사하며 중복 연결·이미 분류한 원본·잘못된 UUID 재사용은 `BANK_TRANSFER_CONFLICT`(409)입니다. 같은 요청 ID 재시도는 이후 취소된 연결을 다시 적용하지 않습니다. 연결 원본의 한쪽만 삭제하면 `BANK_TRANSFER_DELETE_PAIR_REQUIRED`(409)입니다.

### 수동 계좌 간 이체 등록 (2026-11-07)

- `GET /api/properties/{propertyId}/banking/balances/transfer-funds?accountId={UUID}&date={YYYY-MM-DD}` → `{propertyId,accountId,date,accountAvailable,buildings:[{buildingId,available}]}`. 가용 금액은 원 단위 정수 문자열이며 계산 근거가 없으면 null입니다. 이체일 마감부터 현재까지의 최소 일별 보유금으로 이후 입금을 과거에 선사용하지 않습니다. 동이 없는 대상은 buildings가 빈 배열입니다.
- `POST /api/properties/{propertyId}/banking/transfers/manual` → 최신 Workspace. 요청은 `{id,fromAccountId,toAccountId,date,amount,note?,allocations:[{buildingId,amount}]}`입니다. id는 클라이언트 UUID, amount는 양수 정수 원, note는 선택 500자입니다. 미래 날짜와 같은 통장·종료·다른 대상의 통장을 거부합니다. 동이 있으면 중복 없는 활성 동의 이동금액 합계가 전액이어야 합니다. 동이 없으면 allocations는 빈 배열입니다.
- ADMIN / MANAGER 권한을 검사하고 no-store를 반환합니다. 등록은 기존 관리대상 잠금 안에서 통장 전체와 동별 가용 보유금을 다시 검사합니다. 미확인·초과는 `BANK_TRANSFER_BALANCE_REQUIRED` / `BANK_TRANSFER_BALANCE_EXCEEDED`(409), 같은 ID의 다른 내용은 `BANK_REQUEST_CONFLICT`(409)입니다. 동일 요청의 재시도는 취소·삭제 이후에도 이체를 되살리지 않습니다.
- 은행 원본·수납·지출을 생성하지 않습니다. Workspace의 양쪽 행은 `sourceType:TRANSFER_MANUAL`, `transferCandidate:true`, `automaticTransfer:true`, 같은 transferId와 반대 transferAccountId를 가집니다. balance·paymentId·expenseId는 null입니다. 미대사 출금 표시 ID는 이체 ID, 미대사 입금 표시 ID는 이체 ID에서 파생한 안정적인 UUID입니다. deletionGroups는 현재 양쪽 표시 ID를 제공합니다.
- 나중에 같은 통장·날짜·방향·금액의 은행 원본을 가져오면 기존 후보 대사 절차를 사용합니다. 원본 도착 후 표시 ID·sourceType은 실제 은행 원본으로 바뀌며 돈은 다시 반영하지 않습니다. 등록 전에 이미 같은 은행 거래가 있으면 `BANK_TRANSFER_EXISTING_TRANSACTION`(409)으로 중복 생성을 막고 기존 은행 거래에서 이체로 설정하도록 안내합니다. 복수 후보는 기존 모호성 오류로 확인을 요구합니다.
- 기존 `POST /transfers/{id}/cancel`로 양쪽 장부 반영을 함께 취소합니다. 확정 상태의 삭제는 거부하며, 취소 후 `transactions/delete`에 deletionGroups의 두 표시 ID를 함께 보냅니다. 한쪽만 보내면 `BANK_TRANSFER_DELETE_PAIR_REQUIRED`(409)입니다. 실제 원본이 없어도 수동 이체의 삭제 감사 이력을 남기며 원본이 연결돼 있으면 함께 소프트 삭제합니다.

### 한쪽 은행 원본에서 양쪽 이체 반영 (2026-11-06)

사용자 요청에 따라 신규 화면은 `transfer:true, transferAccountId`를 함께 제출합니다. `transferAccountId`는 같은 관리대상의 다른 사용 중 공용 통장이며 수납·기타 입금·비용 배분은 함께 제출하지 않습니다. 출금의 별도 이체 체크는 이 분류로 전환하며 `Expense.accountCode=103` 비용 요청으로 보내지 않습니다. 수동 입금·지출의 새 이체 생성은 아래 별도 계약을 사용합니다.

원본은 한 건만 저장하고 이체에 `103 통장간 거래`(ASSET)를 연결합니다. Workspace는 양쪽 행에 `transferCandidate:true, transferId, transferAccountId, automaticTransfer:true`를 반환합니다. 상대 은행 원본이 아직 없으면 파생 행의 `sourceType`은 `TRANSFER_AUTO`, `id`는 이체 ID, `balance`는 null입니다. 이 행은 실제 은행 원본이나 수납·지출이 아닙니다. 장부 잔액에는 반대 방향으로 한 번 반영하고 실제 은행 확인 잔액은 만들지 않습니다.

상대 통장의 파일 미리보기는 지정 통장·같은 거래일·같은 금액·반대 방향의 미대사 이체가 유일하면 이체 ID와 상대 통장을 제시합니다. 확인 후 `transfer:true, transferAccountId, matchTransferId`로 저장하면 자동 행을 실제 원본으로 대체해 금액은 한 번만 반영합니다. 이미 미분류 원본이 있으면 같은 검증으로 대사하며 이미 수납·비용으로 사용한 원본은 덮어쓰지 않습니다. 같은 날·금액 후보가 여럿이면 `BANK_TRANSFER_MATCH_AMBIGUOUS`(409)로 검토를 요구합니다. 일자가 다르면 자동 대사하지 않습니다. 미리보기 뒤 후보가 바뀌면 `BANK_TRANSFER_CONFLICT`(409), 대응 이체를 일반 수납·비용으로 저장하면 `BANK_TRANSFER_CONFIRM_REQUIRED`(409)입니다.

이 방식의 `cancel`은 양쪽 앱 장부 반영을 함께 제외하고 `CANCELED`로 표시합니다. 원본·실제 은행 확인 잔액·취소 이력은 보존하며 실제 은행 송금을 되돌리는 API는 아닙니다. 취소 후 재시도는 이체를 되살리지 않습니다. 취소 후 상대 원본을 가져와도 같은 이체에 원본만 연결하고 취소 상태를 유지합니다. 활성 자동 이체 원본의 선택 삭제는 `BANK_TRANSFER_CANCEL_REQUIRED`(409)이며 먼저 이체를 취소해야 합니다. 취소 뒤에는 파생 행 ID를 포함한 선택 삭제도 같은 이체의 양쪽 원본 삭제로 처리합니다. 삭제 이력·취소 이력은 보존하며 같은 파일을 새 원본으로 다시 가져올 수 있습니다. 기존 두 원본 연결 방식의 취소는 기존 연결 해제 의미를 유지합니다.

같은 통장·다른 대상·종료 통장은 `INVALID_TRANSFER_ACCOUNT`(400), 103 기존 설정 충돌은 `BANK_TRANSFER_ACCOUNT_CONFLICT`(409)입니다. 전체 등록·대사·취소는 관리대상 행 잠금 안에서 원자적으로 처리합니다.

동별 이동 요청은 `Selection.transferAllocations` 또는 `POST /transfers/from-transaction`의 `allocations`에 `[{buildingId,amount}]`를 보냅니다. 기존 이체의 미설정 이동금액은 `POST /transfers/{id}/allocations`의 `{allocations}`로 확정합니다. 같은 대상의 활성 동·양수 정수 원·중복 없는 동·이체 전액 합계를 검증합니다. 동일 배분의 재시도는 허용하고 이미 확정한 다른 배분은 `BANK_TRANSFER_ALLOCATION_CONFLICT`로 거부합니다. 기존 필드 생략 요청은 호환하지만 동이 있는데 미설정한 이체는 잔고 pending에 표시합니다. 양쪽 Workspace 행과 후속 상대 원본 미리보기는 `transferAllocations`를 반환합니다. Entry의 `transactionId`는 상세 이동용 실제 원본 ID이며 파생 Entry ID와 구분합니다.

2026-11-07 동별 이체 한도: 저장 시 관리대상 잠금 안에서 기존 통장×동 원장을 재조회합니다. 입금 원본에서 설정해도 출금 통장의 소유금을 검증합니다. 보유금이 미확정이면 `BANK_TRANSFER_BALANCE_REQUIRED`(409), 한도 초과는 `BANK_TRANSFER_BALANCE_EXCEEDED`(409)이며 해당 요청 전체를 롤백합니다. 같은 배분의 재시도와 후속 상대 원본 대사는 기존 한도를 다시 소모하지 않습니다. 일반 지출의 확정 API에는 이 제한을 적용하지 않습니다. 은행 원본 이체 화면은 기존 잔고 API의 이체월~현재월 범위를 사용하고 수동 이체는 위 transfer-funds API로 통장 전체 한도까지 조회합니다. 한도 자체를 저장하는 테이블은 추가하지 않습니다. 업무 기준은 [다중 통장 운영](../domain/domainRules.md#다중-통장-운영-2026-10-18)을 따릅니다.

`Selection.transfer`는 선택 입력이며 생략·null은 `false`로 처리합니다. 일반 입출금과 이전 클라이언트의 multipart 요청을 허용하되 명시한 `true`는 유지하고, 잘못된 boolean 값이나 다른 요청 필드의 검증을 완화하지 않습니다.

잔고 응답에 `accounts:[{id,label,status,balance,asOf}]`를 추가하고 bankBalance는 조회 범위에 속한 통장의 확인 잔액 합계입니다. 하나라도 미확인이면 null이며 계좌별 asOf를 표시합니다. 통장 내부 이체는 실제 통장 입출금이며 세대 수납·운영 지출에는 포함하지 않습니다. 동별 이동금액을 저장하면 양쪽 같은 동의 Entry에 반대 부호로 반영합니다. 연결 대기는 pending에 표시하고 연결 완료는 제외합니다. 외부 부담금과 연결 후보 입금에는 accountId를 추가해 기존 같은 통장 회수 제한에 맞는 후보만 선택합니다. 다른 계좌로 받은 외부 부담금 회수는 후속 정책입니다.

수동 기타·동별 입금은 [수동 등록 계약](paymentApi.md#수동-등록확정취소)을 사용합니다. 동별 잔고 조회는 미연결 수동 기타 입금의 transactionId=null을 허용하며, 동별 배분 원장 행은 수동 입금 UUID와 paymentId를 반환합니다. 은행 원본 상세를 만들어 열지 않고 기존 수납 상세를 엽니다. 확정 수동 OTHER는 미배분 기타 입금·외부 회수 후보에, SHARED는 지정 동의 입금에 반영하며 나중에 원본 연결 후에도 한 번만 집계합니다.


### 통장별 동 기준 잔고 조회·확정 (2026-10-18 후속)

`accountId`는 같은 관리대상의 공용 통장만 허용하며 선택 통장은 동별 기준값·원장·입출금·외부 부담금·정산 후보까지 같은 범위로 제한합니다. 전체는 각 통장의 독립 기준일에서 계산한 동별 금액을 합산합니다. 미확정 통장의 금액은 0원으로 보완하지 않습니다. 기존 호출의 accountId 생략 저장은 통장 미분류 호환 자료로 남기며 새 화면은 선택 통장을 항상 보냅니다. 통장별 금액과 은행 실제 확인 잔액은 서로 다른 정보입니다.

기존 자료를 등록할 당시 공용 통장이 하나였다는 사실이 확인되면 금액·날짜·버전·이력을 유지해 원래 통장에 연결합니다. 소속이 불명확하면 legacyOpening의 기존 금액을 보여주고 `/openings`로 명시적인 통장별 확정을 받습니다. 이미 확정된 통장×동 값은 그대로 조회하며 정정은 기존 `/openings/corrections`를 사용합니다. 통장별/동별 탭을 추가하지 않습니다. 2026-11-01 후속 요청으로 기존 통장 행 메뉴에 초기 잔액 정정을 연결했으며 [Client 화면](../../client/docs/bankingManagement.md#통장별-초기-잔액-정정과-기준-잔고-시안-2026-11-01)을 따릅니다. 운영 중 잔액 직접 확인은 아래 2026-10-24 후속 구현과 구분합니다.

기존 독립 은행 실제 잔액 기록 호환 API `POST /balances/account-openings`는 `{id,accountId,cutoffDate,amount,revision}`을 받습니다. amount는 0 이상, 기준일은 오늘 또는 이전 날짜이며 요청 UUID·기대 버전으로 중복·정정 충돌을 검증합니다. 이전 호환 요청은 은행 확인 잔액 참고값을 저장했습니다. 후속 통장 초기 정정은 아래 부과 연동·동별 날짜 통합 계약을 적용하며 통장 행 메뉴에서 진입합니다. 이 호환 API를 아래 운영 중 확인 이력의 구현으로 간주하지 않습니다.


### 계산 잔액 응답

통장 목록 응답 배열은 저장된 최초 등록 순서입니다. 초기 설정의 입력 순서를 유지하고 추가 통장은 뒤에 붙이며 기본 지정 변경·은행명 정정은 순서를 바꾸지 않습니다. 별도 순서 변경 API는 제공하지 않습니다.

accounts의 각 항목은 `calculatedBalance: 원 단위 부호 있는 문자열|null`, `calculationBasisDate: YYYY-MM-DD|null`, `calculationSource: INITIAL_BALANCE|TRANSACTION_LEDGER|UNAVAILABLE`를 반환합니다. 계산 기준은 [통장 거래 원장 정책](../domain/domainRules.md#기준-잔고-기반-통장-계산-잔액-표시-2026-10-18-후속)을 따릅니다. Client의 현재 금액·합계·동별 차이와 대시보드·정산은 같은 calculatedBalance를 사용합니다. 계산값이 없는 모든 응답은 참고 balance로 현재 잔액을 대체하지 않습니다. balance·asOf·confirmation은 기존 저장 자료의 호환 메타데이터이며 현재 금액·합계·정산 점검·화면·보고서에 사용하지 않습니다. 2026-11-21 사용자 정정: 통장별 `lastUpdatedAt: ISO 8601 UTC 시각|null`은 잔액 원천 자료를 실제로 저장·업로드·수정·취소·삭제한 마지막 시각입니다. 조회 월말·오늘·마지막 거래일과 구분하며 단순 조회로 변경되지 않습니다. 은행 원본, 수납, 지출, 확정 초기 잔액·동별 기준값의 저장·정정 이력과 양쪽 통장 이체의 변경 시각을 해당 관리대상·통장별로 집계합니다. 이 시각은 선택 월의 마감 시각이 아니라 해당 통장 자료 전체의 최종 변경 시각이며 은행 직접 확인 기록과 별칭 변경은 포함하지 않습니다. 기존 저장 기록만 사용하므로 기록이 없으면 null이고 오늘로 채우지 않습니다.

`accounts`에는 조회 월 말까지 사용 근거가 있는 통장만 포함하며 같은 계좌 집합으로 동별 합계·입출금·정산을 계산합니다. 같은 관리대상에 속하지만 사용 전인 accountId를 요청하면 응답 accountId는 null이고 해당 월의 전체 통장 결과를 반환합니다. 다른 관리대상의 계좌는 기존대로 거부합니다. 사용 근거 판정은 위 공통 계산 기준을 따르며 해당 월에 사용한 통장이 없으면 accounts·buildings는 빈 목록, 은행 잔액과 기준일은 null입니다.


동별 buildings에 선택 계좌 보고서용 `accountBalances:[{accountId,startBalance,balance}]`를 추가합니다. 기존 통장별 기준값 계산의 결과를 재사용하며 미설정은 null입니다. 통장 미구분 기존 기준값은 특정 계좌로 임의 귀속하지 않고 빈 목록을 유지합니다.

### 선택 통장 상세와 계좌번호 공개

2026-10-18 사용자 요청을 구현합니다. 기존 Bearer 인증·ADMIN / MANAGER 권한·`Cache-Control: no-store`를 적용하며 두 요청 모두 같은 관리대상·미삭제 공용 통장을 확인합니다. 종료 통장은 조회할 수 있습니다. 권한 부족·다른 대상·삭제·비공용·없는 통장은 `403 ACCESS_DENIED`로 구분 없이 거부합니다.

- `GET /api/properties/{propertyId}/banking/account/{id}` → `{propertyId,accountId,updatedAt,bankCode,bankName,last4,holderName,alias,isPrimary,status}`. 번호 원문·암호문·HMAC 없이 끝 네 자리만 반환하며 복호화하지 않습니다.
- `POST /api/properties/{propertyId}/banking/account/{id}/number-reveal` → `{propertyId,accountId,updatedAt,accountNumber}`. 본문 없이 선택 통장 한 건의 전체 번호를 반환합니다. 권한과 소속을 다시 확인하며 원문은 로그·오류에 포함하지 않습니다.

기존 설정용 `/account`, `/account/list` 계약은 유지합니다. 잔액은 기존 조회 월·통장별 잔고 응답을 사용합니다. Client는 상세와 공개 응답의 관리대상·통장·수정 버전·끝 네 자리 일치를 검증하고 상세 정정 후 다른 버전 번호는 표시하지 않습니다. 브라우저 번호 수명은 [Client 설계](../../client/docs/bankingManagement.md#통장별-확인-잔액의-통장-상세)를 따릅니다.

## 은행 코드별 업로드 구현 상태 (2026-10-23)

사용자는 선택한 통장의 은행 코드에 따른 업로드를 구현하고 농협 음수 출금도 포함하도록 지시했습니다. 후속 사용자 요청에 따라 샘플 파일의 확장자로 제한하지 않고 지원 은행 모두 `.xls`·`.xlsx`를 허용합니다. 다음은 실제 코드에 적용한 범위입니다. 이 은행 업로드 변경에는 수동 출금을 포함하지 않았으며 후속 등록 구현은 아래 계약을 따릅니다. 취소·은행 연결은 후속 범위입니다.

| 은행 코드 | 지원 양식의 파일 확장자 |
| --- | --- |
| 국민은행 `004`, 기업은행 `003`, 농협은행 `011`, 수협은행 `007`, 우리은행 `020`, 신한은행 `088` | `.xls`·`.xlsx` |
| 하나은행 `081` | 기존 `.xls`·`.xlsx`·UTF-8 `.csv` |
| 카카오뱅크 `090` | `.xls`·`.xlsx`·기존 UTF-8 `.csv` |

### 은행별 거래 열

아래는 현재 `BankImportFormat`·Reader가 사용하는 열입니다. 헤더의 공백을 정리해 비교하고 상단 탐색 범위에서 찾으며 파일의 행 번호를 고정하지 않습니다. 실제 파일 형식·수식·금액·일시 검증은 기존 Reader를 사용합니다.

| 은행 | 날짜·시간 | 입금 / 출금 | 잔액 | 거래 상대 |
| --- | --- | --- | --- | --- |
| 국민 | 거래일시 | 입금액(원) / 출금액(원) | 잔액(원) | 보낸분/받는분 |
| 기업 | 거래일시 | 입금 / 출금 | 거래후 잔액 | 상대계좌예금주명 |
| 농협 | 거래일자 + 거래시간 | 입금금액(원) / 출금금액(원) | 거래 후 잔액(원) | 거래기록사항 |
| 수협 | 일자 | 입금 / 출금 | 잔액 | 보낸분/받는분 |
| 우리 | 거래일시 | 입금(원) / 지급(원) | 거래후 잔액(원) | 기재내용 |
| 신한 | 거래일시 | 입금액 / 출금액 | 잔액 | 내용 |
| 하나 | 거래일시와 기존 별칭 | 입금액 / 출금액과 기존 별칭 | 잔액 | 적요와 기존 별칭 |
| 카카오 | 거래일시 | 구분·거래금액으로 방향 판정 | 거래 후 잔액 | 내용 |

여러 메모·거래 종류는 열을 구분해 암호화 메모에 보존합니다. 명시적인 합계·집계 행만 제외하고 날짜·금액이 잘못된 실제 거래는 거부합니다. 파일 순번·파일명·조회 기간은 은행 고유 거래번호로 사용하지 않습니다. 하나·카카오 CSV는 검증된 기존 양식만 허용하며 사용자 임의 컬럼 매핑은 제공하지 않습니다.

`BankImportFormat`이 지원 여부·확장자·은행별 필수 헤더를 함께 관리합니다. `012` 등 별도 기관 코드와 부산은행 `032`를 은행명으로 추측해 허용하지 않습니다. 명시한 은행 규칙의 헤더가 맞지 않으면 다른 은행이나 범용 파서로 우회하지 않습니다. 하나은행의 기존 입금 전용 CSV만 해당 코드 안에서 호환합니다. 모든 업로드 진입점은 저장된 코드와 실제 파일 형식을 검사합니다.

- Workspace.accounts에 `bankCode`, `importSupport: { enabled, extensions, message }`를 반환합니다. 이 값은 은행 원본 지원 정보입니다. 원본 미지원은 `enabled=false`, 빈 extensions이며 2026-11-21 후속 구현부터 통장 관리에서는 아래 공통 양식으로 업로드합니다. 사용 종료 통장의 기존 신규 입력 금지는 유지합니다.
- 은행 원본 전용 `/payments` 호환 경로의 미지원은 `400 BANK_IMPORT_UNSUPPORTED`입니다. 통장 관리의 미지원 은행은 아래 공통 양식만 허용하며, 잘못된 확장자·실제 파일 형식은 `400 INVALID_BANK_FILE`, 헤더 불일치는 `400 INVALID_BANK_HEADER`입니다.
- 신한은 `내용`을 상대 표시로 읽습니다. 여러 메모·거래 종류는 열 위치를 붙여 기존 암호화 memo에 함께 보존합니다. 기업의 예금주가 빈 행은 거래내용을 표시하되 자동 세대 매칭에서 제외합니다. 거래 상대 정보를 임의의 주민 이름으로 바꾸지 않습니다.
- 농협 음수 출금은 양수 금액의 `INCOME`으로 정규화하고 memo에 `은행 원문 출금금액(원): -금액`을 보존합니다. 이는 실제 잔액 증가를 표현한 구현 선택이며 원지출 취소나 운영 수입을 자동 확정한 의미가 아닙니다. 자동 세대 후보·최초 자동 수납·이후 일치 입금 일괄 처리에서 제외하고 PENDING으로 보존합니다. 제외 여부는 payments.auto_match_eligible에 저장합니다. 관리자가 명시적으로 분류할 수 있으며 기존 일반 양수 금액·방향 구조를 유지합니다.
- 신규 입금은 시간 또는 잔액이 제공되면 `income:v2` 식별에 포함합니다. 고유 거래번호가 있거나 시간·잔액이 모두 없는 기존 양식은 기존 키 규칙을 유지합니다. 저장된 기존 키·원본 ID는 변경하지 않습니다. 같은 통장 원본의 일시·잔액을 대조해 교차 재업로드를 제외하고 차이가 확인된 별도 입금은 보존합니다.
- 과거 자료의 정보가 부족하거나 동일 일시·잔액의 상대가 달라 중복 여부를 입증하지 못하면 `409 BANK_DUPLICATE_REVIEW_REQUIRED`로 해당 요청 전체를 거부합니다. 현재 별도 관리자 대사 화면이나 행별 강제 통과 API는 없습니다. 삭제된 원본은 유효 중복에서 제외하며 새 원본으로 다시 가져올 수 있습니다.
- 미리보기는 `period: { from, to }`로 원본 파일 전체 거래 기간을 반환합니다. 날짜·시간 셀 내부 줄바꿈과 은행별 명시적 집계 행을 처리하며 실제 거래의 잘못된 일시·금액은 거부합니다.

은행별 파서·중복 판정의 회귀 검사 범위는 [Server 통장 설계](../../server/docs/bankingManagement.md)를 참조합니다.


## 미지원 은행의 공통 양식 업로드 (2026-11-21)

사용자는 은행 원본 미지원 통장에 제공한 공통 양식을 적용하고, 지원 은행에는 기존 원본 업로드를 유지하도록 지정했습니다. `/banking/import/preview`와 `/banking/import`의 기존 요청 형태를 유지하며 서버가 선택 통장의 은행 코드 지원 목록으로 파서를 결정합니다. 별도 양식 선택 파라미터는 받지 않습니다. 지원 은행의 잘못된 헤더를 공통 양식으로 우회하지 않습니다. 초기 등록·기존 `/payments` 업로드의 지원 범위는 변경하지 않습니다.

- 공통 양식은 `.xlsx`이며 첫 행은 `거래일`, `거래시간`, `입금자·거래내용`, `입금액`, `출금액`, `거래 후 잔액`, `메모` 순서입니다. 열 이름과 순서를 검증하고 거래시간·잔액·메모의 값은 생략할 수 있습니다.
- 날짜·내용과 입금/출금 중 한쪽의 양수 정수 금액을 검증합니다. 최대 5MB·5,000행, 실제 파일 형식·압축·수식 검사는 기존 Reader를 재사용합니다. 헤더만 있는 파일은 `EMPTY_BANK_FILE`입니다.
- 미리보기는 저장하지 않습니다. 기존 입금 매칭·인계 이전 제외·거래 식별·통장별 중복 대조·이체 제안을 공유합니다. 확정 시 원본 파일을 다시 읽고 기존 관리대상 잠금 안에서 선택 전체를 원자적으로 저장합니다. 응답 유실 후 같은 파일·선택 재시도는 기존 거래 식별과 DB 제약을 사용하며 양식 간 같은 거래도 한 번만 반영합니다. 식별에 필요한 원본 시간·잔액을 임의로 바꾸지 않아야 합니다.
- Client의 다운로드·화면 배치는 [통장 화면](../../client/docs/bankingManagement.md#미지원-은행의-공통-양식-업로드-2026-11-21)을 따릅니다.

## 수동 지출 등록 API (2026-10-23)

상태: **등록·배분·조회 구현**. 업무 기준은 [도메인 규칙](../domain/domainRules.md#수동-지출-등록-2026-10-23-후속-확정)을 따릅니다. 앞의 수동 출금 계약 제안 중 다음 경로만 구현했습니다.

`POST /api/properties/{propertyId}/banking/expenses/manual`

요청은 `{ id, accountId, date, amount, category, note?, mode, allocations }`입니다. `id`는 클라이언트 요청 UUID이자 저장된 수동 지출 ID이고 `accountId`는 필수입니다. 금액은 양수 원 단위 1~15자리 숫자 문자열, date는 실제 출금일입니다. 지출명·메모·배분 대상과 한도는 기존 Expense 계약을 재사용하며 규칙 저장은 받지 않습니다. ADMIN / MANAGER·같은 관리대상의 사용 중 공용 통장·관리 시작·오늘 또는 이전 날짜를 검증합니다. 기준 잔고 날짜와 무관하게 과거 등록을 허용합니다.

응답은 최신 Workspace입니다. 수동 지출의 `rows[].id`는 지출 ID이며 `expense.id`와 같습니다. `sourceType=MANUAL`, `direction=EXPENSE`, `status=CONFIRMED`, `paymentId/time/balance=null`, `ruleKey=''`로 반환합니다. 은행 원본 행은 `sourceType=BANK_IMPORT`이며 기존 ID 의미를 유지합니다. 수동 ID를 은행 원본 선택 삭제 API에 보내지 않습니다.

등록과 전체 배분은 같은 관리대상 잠금·트랜잭션에서 저장합니다. 같은 사용자·대상·요청 ID와 같은 내용의 재시도는 중복 반영하지 않고 다른 내용은 `BANK_REQUEST_CONFLICT`입니다. 날짜 오류는 `INVALID_MANUAL_EXPENSE_DATE`, 금액 오류는 `INVALID_MANUAL_EXPENSE`이며 기존 통장·권한·배분 오류를 함께 사용합니다.

수동 지출은 거래·지출 목록·월별 지출 합계·엑셀·동별 원장과 통장 계산 잔액에 반영됩니다. 외부 부담분은 관리 동 지출 합계에서 제외하며 기존 정산으로 회수합니다. 은행 확인 잔액·확인 시각은 변경하지 않습니다. 기준일 이전 출금은 기존 누적·역산 계산을 따릅니다. 감사 보존 삭제와 은행 출금 연결은 후속 구현을 따릅니다. 수동 지출 취소·별도 연결 해제·확정 지출 병합은 후속 범위입니다.


## 사용 종료 통장 조회 계약 (2026-10-23 후속)

[사용 종료 통장 표시 정책](../domain/domainRules.md#사용-종료-통장-표시-2026-10-23-후속-확정)을 적용합니다. 거래 Workspace.accounts에 `availableFrom: YYYY-MM-DD`, `closedOn: YYYY-MM-DD|null`, `hasHistory: boolean`을 추가합니다. availableFrom은 등록 사용 시작일과 실제 은행 거래·수납·지출 중 이른 날짜입니다. 동별 기준값·최초 잔고·직접 잔액 확인은 사용 시작을 앞당기거나 hasHistory를 true로 만드는 근거가 아닙니다. Client는 조회 월 말보다 시작이 늦은 통장과 미사용 종료 통장을 제외하고 사용한 종료 통장은 종료 월까지만 거래·지출 필터에 표시합니다. Workspace의 원본 이력은 유지합니다.

잔고 API는 서버에서 월별 노출 범위와 잔액·동별 자금·미회수 외부 부담금 예외를 판정하여 accounts와 계산 범위를 함께 반환합니다. 숨겨진 같은 관리대상 accountId는 accountId=null의 전체 통장 결과로 복원합니다. 설정의 통장 상세·과거 기록은 표시 제외로 삭제하지 않습니다. 기존 bank_accounts의 status·valid_from·valid_to와 사용 자료를 활용하므로 새 컬럼·Migration은 추가하지 않습니다.


## 은행 잔액 직접 확인 API (2026-10-24)

2026-11-06 최종 사용자 정정으로 Client의 직접 확인·이력·확인 금액 표시를 제거했습니다. 아래 API와 DB 이력은 기존 기록의 호환을 위해 보존하며 현재 장부의 계산 시작값이나 금액·합계 대체값으로 사용하지 않습니다.

상태: **등록·이력 조회·취소 및 잔고 조회 연동 구현**. 최초 제안에서 확정한 실제 계약이며 업무 기준은 [도메인 규칙](../domain/domainRules.md#운영-중-은행-잔액-직접-확인-2026-10-24), 저장 구조는 [ERD](../domain/erd.md#은행-잔액-직접-확인-저장-2026-10-24)을 따릅니다.

| 메서드 | `/api/properties/{propertyId}/banking/balances` 아래 경로 | 요청 / 응답 |
| --- | --- | --- |
| POST | `/checks` | `{id,accountId,amount,checkedAt,sourceType,memo?}` → `{saved:true}` |
| GET | `/checks?accountId=UUID` | `{propertyId,accountId,checks}` |
| POST | `/checks/{id}/cancel` | `{id: 취소 요청 UUID,reason}` → `{saved:true}` |

amount는 0 이상 원 단위 1~15자리 숫자 문자열, checkedAt은 오프셋이 포함된 실제 확인일시이며 미래시점은 거부합니다. sourceType은 `BANK_APP / INTERNET_BANKING / OTHER`, memo는 선택 500자, 취소 reason은 필수 500자 이내입니다. checkedBy·createdAt·취소 처리자와 시각은 인증 정보·서버 시계로 기록합니다. ADMIN·통장 소속·사용 상태와 이력 처리 범위는 업무 기준을 따릅니다. 모든 응답은 `Cache-Control: no-store`입니다.

checks는 실제 확인시점·기록시점 내림차순의 전체 이력이며 각 행은 `{id,amount,checkedAt,sourceType,checkedBy,checkedByName,memo,createdAt,canceledAt,canceledBy,canceledByName,cancelReason}`입니다. 메모·사유가 없으면 null이고 취소 원문도 유지합니다. checkedByName은 기록한 계정의 표시명이며 주민 실명으로 추정하지 않습니다. 화면 페이지는 Client에서 나눕니다.

등록은 같은 UUID·사용자·통장·본문이면 재시도 성공이며 다른 내용은 `409 BANK_CHECK_CONFLICT`입니다. 취소는 같은 요청 UUID·처리자·사유만 재시도 성공이고 이후 등록 재시도로 취소를 복원하지 않습니다. 미래 확인시점은 `400 INVALID_BANK_CHECK_TIME`, DTO 형식 오류는 `400 INVALID_REQUEST`이며 권한·통장 오류는 기존 계약을 재사용합니다.

잔고 응답의 통장별 accounts에 `confirmation: {source,sourceId,date,time,precision,status,method}|null`, `comparisonTimeDifferent: boolean`을 추가합니다. 기존 balance/asOf는 선택된 실제 확인값, calculatedBalance는 별도 계산값입니다. source는 `BANK_IMPORT / HANDOVER / ACCOUNT_OPENING / DIRECT_CHECK / MULTIPLE`, precision은 `DATE / TIME / DAY_END`, status는 `READY / ORDER_UNCLEAR / BALANCE_MISSING`입니다. 직접 확인일 때 method에 확인 방법을 반환하고 나머지는 null입니다. 복수 출처·순서 불명확일 때 sourceId는 null일 수 있으며 DATE·DAY_END에는 가상 시각을 만들지 않습니다.

순서 불명확은 확인 금액을 null로 반환하고 최신 거래 잔액 미제공 상태도 보존합니다. 2026-11-01 후속 화면은 장부를 기본 표시하되 은행 확인 자료의 상태를 별도 안내합니다. 실제 확인값과 월말 계산시점의 차이는 comparisonTimeDifferent로 보존하며 장부·동별 차액 계산에는 사용하지 않습니다. 원천·과거 월·합계 해석은 업무 기준을 따르며 가상 거래·새 계산 시작값을 생성하는 API는 없습니다. 날짜·시각 충돌의 강제 대사는 후속 범위입니다.

## 신규 동 통장 선택·보유금 인계 계약 설계 (2026-10-26)

상태: **설계 / 미구현**. 업무 기준은 [신규 동 인계 정책](../domain/domainRules.md#운영-중-신규-동-추가와-장부-인계-2026-10-26), 저장 영향은 [ERD](../domain/erd.md#운영-중-신규-동-인계-저장-설계-2026-10-26), 최종 요청은 [세대 관리 계약 설계](unitManagementApi.md#운영-중-신규-동-인계-계약-설계-2026-10-26)를 참조합니다.

- 기존 통장은 서버가 현재 같은 관리대상의 사용 중 공용 통장인지 확인합니다. 새 통장은 최종 확정 요청에서 생성하며 새 계좌 참조를 실제 ID로 연결합니다. 기존 계좌 정보 수정 API로 다른 통장을 덮어쓰지 않습니다.
- 통장 실제 잔액과 통장×신규 동 보유금은 각각 미설정을 표현할 수 있어야 합니다. 현재 초기 인계의 전체 금액 필수 계약을 그대로 적용하지 않습니다. 후속 보유금 최초 입력은 실제 확인 날짜를 받으며 기존 동의 날짜·금액 전체를 다시 확정하지 않도록 설계합니다.
- 현재 `/openings`는 같은 통장의 기준일 일치, `/openings/corrections`는 등록된 모든 동의 값·버전을 전제로 합니다. 신규 동마다 다른 기준일을 지원하려면 두 요청의 대상 범위·기준일·버전 계약과 조회 응답을 함께 바꿔야 합니다. 현재 단일 cutoffDate만으로 모든 동의 새 기준을 표현한 것으로 보지 않습니다.
- 실제 송금 원본과 인계 시작값이 같은 자금을 두 번 반영하지 않도록 기준일 마감 포함 여부·원본 연결을 설계합니다. 같은 관리대상의 두 통장 간 이동은 기존 내부 이체를 검토하되 동별 보유금까지 자동 이동된 것으로 표시하지 않습니다. 동 간 귀속 조정은 이번 범위에 추가하지 않습니다.
- 동별 잔액·통장 계산 잔액·전체 합계는 기준값과 거래 적용 구간을 확인한 경우에만 반환해야 합니다. 신규 동 인계 전 구간과 인계 후 미확인 구간을 구분하고, 기존 은행 확인 잔액은 별도 실제 자료로 유지합니다. 운영 중 직접 잔액 확인 API를 동별 시작 보유금 등록이나 계산 시작값 정정의 대체로 사용하지 않습니다.

선택 통장은 신규 동의 납부 안내 계좌로도 사용하도록 사용자 정책을 확정했습니다. 해당 동의 안내 계좌 연결을 새로 설계하되 기존 동의 고지서 납부 계좌나 관리대상 기본 통장·과거 고지서 스냅샷을 자동 변경하지 않습니다. 이는 동별 전용 계좌나 배타적인 거래 제한을 추가한다는 의미가 아닙니다. 이후 안내 계좌 변경·사용 종료 시 전환은 후속 범위입니다. 상세 요청·응답·오류 코드는 아직 정의하지 않았습니다.

## 후속 정책과 계약 검토

- 수동 지출 은행 연결·원본 삭제의 처리는 아래 2026-11-27 계약을 따릅니다. 수동 지출 취소·별도 연결 해제·이미 확정된 두 지출의 병합은 후속 범위입니다.
- 식별 정보가 부족한 중복 거래의 관리자 검토·대사 UI와 강제 통과 API는 없습니다. 현재 `BANK_DUPLICATE_REVIEW_REQUIRED`로 요청을 거부합니다.
- 농협 음수 이동의 원지출 환입·취소 연결, 농협·수협의 별도 기관 코드 양식, 서로 다른 계좌의 외부 회수는 후속 검토입니다.

후속 저장 책임은 [ERD](../domain/erd.md#후속-저장-설계-지출-취소은행-연결), 업무 판단은 [도메인 규칙](../domain/domainRules.md)을 따릅니다.


### 초기 등록의 입출금과 동 없는 지출 (2026-10-31)

초기 등록 전의 파일 지원·미리보기·최종 선택 저장은 [등록 API](propertyRegistrationApi.md#초기-입출금-등록-2026-10-31)를 따릅니다. 운영 업로드의 기준일 이전 차단을 이 경로 때문에 제거하지 않습니다. 초기 저장한 기준일까지 입금은 내부 OPENING 상태로 실제 원본·용도를 보존하며 통장 거래 목록에는 확정 이력으로 표시합니다. 이 상태를 일반 확정·취소·충당 대상으로 임의 전환하지 않습니다.

동 구분 없는 관리대상의 지출은 기존 expense·manual expense 요청의 mode=PROPERTY와 allocations=[]를 허용합니다. 실제 동이 있는 대상의 PROPERTY 또는 PROPERTY에 배분 행을 붙인 요청은 거부합니다. 다른 mode에는 기존 실제 부담처와 합계 검증을 유지합니다. 지출 전액을 expenses.total_amount에 보관하고 가상 동·외부 부담금으로 만들지 않습니다. Client는 등록·상세에서 동별 배분을 숨기며 일반 입금 배분에는 PROPERTY를 허용하지 않습니다.

## 초기 기준 정정 기한과 감사 이력 (2026-11-01)

동별 `/banking/balances/openings/corrections`와 독립 통장 `/account-openings` 요청에 필수 `reason`(공백 제외 1~500자)을 추가합니다. 기대 버전·전후 값·요청 ID의 기존 충돌 계약을 유지하며 성공한 동일 요청은 기한 후에도 중복 적용하지 않습니다. 최초 동별 기준값 추가도 기한 종료 뒤에는 거부합니다. 잔고 Workspace는 `correctionDeadline:date|null`, `initialCorrectionAllowed:boolean`을 반환합니다. 기한은 [초기 기준 정책](../domain/domainRules.md#초기-기준일시작-금액-정정-기한-2026-11-01)을 따르며 종료 요청은 409 `INITIAL_BALANCE_LOCKED`입니다. 공통 정정 이력은 [인계 조회](billingApi.md#초기-기준-정정-2026-11-01)의 corrections로 조회합니다. 은행 잔액 직접 확인 API는 이 기한의 적용 대상이 아닙니다.


## 통장 초기 기준일과 부과 연동 (2026-11-01)

정책은 [도메인 규칙](../domain/domainRules.md#통장-초기-기준일부과-시작월동별-보유금-연동-2026-11-01)을 따릅니다.

- `GET /api/properties/{propertyId}/banking/balances/initial-billing-impact?accountId={id}&cutoffDate=YYYY-MM-DD`: 관리 권한 확인 후 `{primary,dateChanged,changed,previousMonth,nextMonth,missingMonths:[{month,unitCount,amount,initialSettings}],blockedReason,token}`을 반환합니다. no-store 조회이며 저장하지 않습니다. initialSettings는 과거 설정이 없어 초기 기본 항목을 사용할 월입니다.
- `POST .../account-openings`: 기존 `{id,accountId,cutoffDate,amount,revision,reason}`에 선택 `billingToken`, `confirmBilling`, `buildings:[{buildingId,amount,revision}]`를 추가합니다. 부과월 변경·누락 청구가 있으면 최신 토큰과 true 동의가 필수입니다. 등록된 동의 날짜가 바뀌거나 통장 시작 금액을 정정하면 모든 해당 동의 금액·버전이 필수입니다. 날짜가 같아도 전달한 동별 금액을 함께 정정하고, 실제 금액·날짜가 그대로인 동은 버전을 증가시키지 않습니다. 동별 기준값이 없는 통장에는 동별 행을 자동 생성하지 않습니다. 인계 출처 통장도 선택 통장의 독립 정정 버전으로 기록합니다.
- 저장은 관리대상 잠금 아래 계획을 다시 계산하며 확인 누락·변경은 `INITIAL_BILLING_CONFIRMATION_REQUIRED`, 확정 수납은 `INITIAL_BILLING_HAS_RECEIPTS`, 이미 충당한 인계 선납은 `INITIAL_BILLING_HAS_APPLICATIONS`, 기존 부과 제외는 `INITIAL_BILLING_HAS_CHARGES`, 설정 근거 없음은 `INITIAL_BILLING_SETTINGS_REQUIRED`, 동별 확인 누락은 `INITIAL_BUILDING_CONFIRMATION_REQUIRED`로 전체 거부합니다. 기존 권한·기한·버전·거래 재분류 차단·재시도 계약을 유지합니다.
- `account-openings`의 동별 시작 금액 합계가 요청한 통장 시작 금액보다 크면 `409 INITIAL_BUILDING_TOTAL_EXCEEDED`로 통장·동별 금액·정정 이력을 모두 저장하지 않습니다. 일부 남은 금액은 자동 배분하지 않습니다.
- 통장 상세의 정정 내역은 [공통 인계 조회](billingApi.md#초기-기준-정정-2026-11-01)의 `corrections[].bankAccountId` 또는 인계 상세의 통장 대상 ID로 해당 통장 이력만 표시합니다. 저장 구조와 재시도 본문은 바꾸지 않습니다.
- 동별 `openings` / `openings/corrections`는 선택 통장 초기 기준일이 있으면 같은 날짜만 허용합니다. 다르면 `CASH_OPENING_BANK_DATE_MISMATCH`입니다. 날짜 변경은 통장 초기 정정에서 처리하며 운영 중 은행 확인 기록에는 영향을 주지 않습니다.

### 잔고 월 기간 조회 (2026-11-01)

기존 `month`는 종료 월이며 선택 `startMonth`가 없으면 같은 한 달로 조회합니다. 둘 다 `YYYY-MM`으로 검증하고 시작 월이 종료 월보다 늦으면 400 `INVALID_BALANCE_PERIOD`를 반환합니다. `startMonth`를 응답에 포함합니다. 동별 기초 잔고는 시작 월 전월 말, 입출금은 전체 기간 합계, 기말 잔고와 통장 장부는 종료 월 말 기준입니다. 종료 통장은 사용 기간이 조회 기간과 겹치고 실제 사용 이력이 있을 때 포함합니다. 기존 권한·금액 문자열·no-store 계약은 유지하며 저장 구조나 Migration은 추가하지 않습니다.

## 지출 계정과목 선택 (2026-11-06)

수동 지출 요청과 `Selection.expense` / 출금 확정 요청에 선택 필드 `accountCode`를 추가합니다. 값은 `800~899`의 세 자리 문자열이며 생략·null은 기존 자동 매칭을 뜻합니다. 해당 대상의 등록된 비용 과목 또는 기본 비용 코드만 허용합니다. 없는 추가 코드·다른 유형은 `400 INVALID_ACCOUNTING_ACCOUNT`이며 지출·배분·계정 생성은 모두 롤백합니다. 같은 요청 재시도에서 최초 선택이 바뀌면 `409 BANK_REQUEST_CONFLICT`입니다.

Workspace는 `expenseAccounts: [{code,name}]`를 코드순으로 반환합니다. 회계 시작 설정 전에도 기본 비용 코드를 제공하고, 설정된 대상의 추가 비용 과목을 포함합니다. 조회는 계정을 생성하지 않습니다. `rows[].expense`는 표시용 `accountCode`·`accountName`(미연결 시 null)을 포함하며 최신 회계 정정을 우선합니다. `rules[].accountCode`는 같은 내용의 후속 출금에 과목을 제안합니다. 화면의 미지정 표시는 회계 시작 월 설정이나 비용 확정을 대신하지 않습니다.

선택은 기존 지출 확정 권한을 사용합니다. 저장 후 회계 정정은 [손익 API](incomeStatementApi.md#지출-계정과목-매칭)의 ADMIN 권한·revision을 유지합니다. 외부 부담·통장 잔액·원본 금액과 기존 자동 매칭은 그대로 재사용합니다. 초기 설정 입력도 [관리대상 등록 API](propertyRegistrationApi.md)의 동일한 선택 필드를 사용합니다.

### 업로드 세대 검색 정보 (2026-11-06)

관리자용 Workspace의 `units`는 `{id,label,residentNames}`를 반환합니다. 기존 수납 원장의 선택 가능한 세대·현재 소속 주민 이름을 그대로 전달하며 별도 주민 검색 API나 이름 기반의 확정 정책을 추가하지 않습니다. Client는 동·호수·대표 및 가족 이름으로 후보를 검색하고 실제 세대 UUID만 제출합니다.


### 취소 이체 묶음 선택과 수동 지출 삭제 (2026-11-07)

Workspace는 `deletionGroups: [{id,transactionIds: UUID[2],requiresCancellation:boolean}]`를 반환합니다. 현재 살아 있는 연결된 두 표시 행을 제공하고 과거 재연결 이력을 중복 묶지 않습니다. 확정 이체는 requiresCancellation=true이며 먼저 `/transfers/{id}/cancel`을 실행해야 합니다. 취소 후 한쪽 선택·해제는 다른 통장·페이지의 반대쪽에도 적용합니다. 선택 확인창에는 양쪽 통장과 금액을 표시하며 두 ID를 같은 삭제 요청에 보냅니다. 한쪽만 보내면 BANK_TRANSFER_DELETE_PAIR_REQUIRED, 확정 상태면 BANK_TRANSFER_CANCEL_REQUIRED이며 전체 변경을 롤백합니다. 자동 생성 상대 행의 ID도 표시 ID로 전송하고 서버가 실제 원본으로 해석합니다.

manualExpenseIds는 MANUAL 지출만 허용합니다. 삭제자·시각을 기록해 활성 목록·잔고·손익에서 제외하되 확정 원본·배분·분류 이력은 보존합니다. 활성 103 연결은 먼저 해제해야 하며 삭제하면서 이체를 자동 취소하지 않습니다.


## 수동 지출과 은행 출금 연결 (2026-11-27)

상태: **코드 구현, 운영 미배포**. 업무 기준은 [도메인 확정 정책](../domain/domainRules.md#수동-지출과-은행-출금-연결-2026-11-27-사용자-확정)이며 [Client](../../client/docs/bankingManagement.md#수동-지출-은행-연결-2026-11-27)·[Server](../../server/docs/bankingManagement.md#수동-지출-은행-연결-2026-11-27)에서 화면·트랜잭션을 구분합니다.

- `POST /api/properties/{propertyId}/banking/transactions/{id}/manual-expense`: `{expenseId: UUID}` → 최신 Workspace, `Cache-Control: no-store`. `{id}`는 실제 저장된 은행 출금 원본 ID입니다. ADMIN / MANAGER·현재 관리대상 권한을 서버에서 검사합니다.
- `/import`의 `selection.rows[]`는 선택 `manualExpenseId`를 받습니다. 이 필드는 출금에만 허용하고 `expense`, 입금 분류, 이체 선택·상대 통장·배분과 함께 지정할 수 없습니다. 서버는 파일을 다시 읽어 실제 원본을 확인하고 저장·연결을 선택 전체와 한 트랜잭션으로 처리합니다.
- 지출 확정의 `Expense` 요청에는 선택 `separateExpense: boolean`을 추가합니다. 생략·null은 false입니다. 미연결 수동 지출 중 같은 통장·날짜·금액의 후보가 있으면 `409 EXPENSE_DUPLICATE_REVIEW_REQUIRED`이며, 기존 지출 연결 또는 서로 다른 거래라는 명시적 확인이 필요합니다. 확인은 지출 새 확정에만 사용하고 기존 확정 본문을 수정하지 않습니다.
- 불일치·은행 지출 기확정·이체·수동 지출 삭제/기연결·다른 연결 본문은 `409 EXPENSE_BANK_LINK_CONFLICT`, 소속 원본 없음은 `404 BANK_TRANSACTION_NOT_FOUND`, 연결 중 수동 지출 삭제는 기존 `409 EXPENSE_DELETE_NOT_ALLOWED`입니다.
- Workspace는 연결 전 수동 행을 제거하고 은행 원본 행 하나에 기존 `expense.id`, 과목·메모·배분을 반환합니다. `expense.manualBankLinked=true`는 기존 수동 지출의 은행 연결을 뜻합니다. 최초 등록 출처는 DB에서 MANUAL로 유지하고 행의 `sourceType`은 표시 원본 기준 BANK_IMPORT입니다. 원본 삭제 뒤 같은 지출 ID의 MANUAL 행이 다시 표시됩니다.

### 중복 실행·재시도·삭제 결과 확인

별도 요청 키 대신 **은행 원본 ID와 지출 ID의 일대일 관계**를 사용합니다. 같은 쌍의 반복·동시 연결은 한 번만 반영하고 같은 은행 원본에 다른 지출을 지정하면 충돌합니다. 하나의 수동 지출에 서로 다른 출금을 연결하는 동시 요청도 하나만 성공합니다. 지출 본문·배분을 복제하지 않으며 관리대상 잠금과 원본 UNIQUE·감사 PK·지연 검증으로 최종 상태를 보장합니다.

응답 유실·화면 이탈은 실패로 단정하지 않고 Workspace의 은행 원본과 `expense.id`를 확인하거나 같은 쌍으로 재시도합니다. 연결된 원본 삭제 후 늦게 도착한 연결 요청은 최신 결과만 반환하고 원본·연결을 되살리지 않습니다. 같은 파일·같은 연결 선택의 업로드 재시도도 원본 키와 연결 감사를 확인합니다. 삭제 뒤 재업로드를 새 거래로 만드는 기존 일반 업로드와 구분하며, 연결 요청의 자동 복원은 하지 않습니다.

원본 선택 삭제는 삭제 감사와 MANUAL 지출의 연결 해제를 원자적으로 수행합니다. 기존 지출·동별 배분·외부 회수는 유지합니다. 수동 지출 ID를 함께 삭제 요청에 넣어 연결 중 삭제 차단을 우회할 수 없으며 전체를 거부합니다. 별도 연결 해제 API와 이미 확정된 두 지출의 병합 API는 제공하지 않습니다.

## 관리비 과납 환급

관리자 권한으로 실제 확정 세대 입금의 반환 가능액을 실제 은행 출금에 연결합니다. 2026-12-05 사용자 확정으로 세대의 납부 상태와 관계없이 실제 확정 입금을 대상으로 합니다. 비용 Expense는 생성하지 않습니다.

- `GET /api/properties/{propertyId}/payments/refunds/candidates?date=YYYY-MM-DD`: 출금일까지 입금된 CONFIRMED HOUSEHOLD 후보. `paymentId, unitId, label, payer, date, amount, available, refunded` 배열. 금액은 원 단위 문자열이며 `available = 원입금액 − 모든 ACTIVE 환급`. 세대 미납액과 ACTIVE 충당액은 반환 가능액에서 차감하지 않습니다. OPENING·삭제·미확정·취소·기타 입금과 출금일 이후 입금은 제외합니다.
- `POST /api/properties/{propertyId}/payments/refunds/match`: 조회용 본문 `{ date, amount, payer }`로 자동 매칭 제안을 읽습니다. 이름을 URL에 넣지 않으며 저장·충당·환급 차감은 하지 않습니다. 응답 `{ propertyId, status, candidate }`의 status는 `MATCHED / NO_MATCH / AMOUNT_MISMATCH / AMBIGUOUS`이며 MATCHED일 때만 기존 Candidate 구조의 candidate 한 건을 반환합니다. 이름은 기존 NFC·공백 제거 정규화로 완전 일치하고, 후보의 현재 `available`이 출금액과 정확히 같은 경우에만 매칭합니다. 다른 세대의 동명이인 이력이 있거나 정확 일치 원입금이 여러 건이면 AMBIGUOUS로 처리합니다. 반환 가능액이 없는 입금·출금일 이후 입금은 제외합니다.
- `POST /api/properties/{propertyId}/payments/refunds/automatic`: 기존 Create와 같은 `{ id, transactionId, paymentId }` 본문을 사용합니다. 관리자가 환급으로 분류한 출금만 확정하며, 잠금 아래 충당을 갱신한 후 저장된 실제 출금의 이름·날짜·금액으로 재매칭합니다. 현재 자동 후보가 제출한 paymentId와 다르면 `PAYMENT_REFUND_MATCH_CHANGED`로 전체 롤백합니다. 미리보기의 이름·금액을 저장 근거로 신뢰하지 않습니다. 이미 저장한 동일 UUID·출금·원입금은 최신 후보가 소진됐더라도 저장 결과를 반환하고, 취소된 동일 요청은 재활성하지 않습니다.
- `POST /api/properties/{propertyId}/payments/refunds`: `{ id: 요청UUID, transactionId: 실제출금UUID, paymentId: 원입금UUID }`. 출금 전액을 연결합니다. 원입금보다 앞선 출금·미래 출금·관리 시작 전 출금·비용/이체로 이미 분류된 출금·다른 관리대상 원본은 거부합니다. 관리대상 잠금 안에서 현재 충당을 갱신하고 반환 가능액을 재검증합니다. 환급 저장 후 남은 원입금액보다 활성 충당액이 크면 해당 입금의 기존 충당을 취소하고 잔여 금액을 다시 충당합니다. 원입금과 취소 충당 이력은 보존하며 환급·충당·감사는 같은 트랜잭션으로 커밋·롤백합니다. 청구액은 환급으로 변경하지 않습니다. 50,000원 완납 입금의 전액 환급은 다른 입금이 없을 때 납부 반영액 0원·미납 50,000원으로 조회됩니다.
- `POST /api/properties/{propertyId}/payments/refunds/{id}/cancel`: 연결을 취소하고 가용 입금액 복구 후 미납에 재충당합니다. 은행 송금·원입금 원본은 유지합니다.

변경 응답은 `{ id, paymentId, unitId, buildingId: UUID|null, bankTransactionId, accountId, date, amount, status: ACTIVE|CANCELED }`. 재시도는 같은 UUID와 동일 본문을 보냅니다. 동일 UUID의 다른 본문은 `PAYMENT_REQUEST_CONFLICT`, 취소된 UUID 재전송은 CANCELED 결과를 반환하며 되살리지 않습니다. 새 작업은 새 UUID를 사용합니다. 취소도 반복 호출에 안전합니다. 응답 유실·타임아웃은 실패 확정이 아니며 동일 요청을 재시도해 결과를 확인합니다. 모든 응답은 no-store입니다.

은행 업로드 `Selection`은 일반 지출 대신 `{ id: 미리보기행UUID, refundPaymentId: 원입금UUID, refundRequestId: 요청UUID }`로 지정할 수 있습니다. 자동 매칭으로 채운 선택은 `automaticRefund:true`를 함께 보내며 서버에서 실제 원본을 재매칭합니다. expense/manualExpenseId/이체/입금 분류와 혼합하지 않습니다. 파일 저장과 환급 연결은 같은 트랜잭션으로 성공·롤백됩니다. 같은 파일·선택의 재시도는 은행 중복 키와 환급 UUID를 재사용합니다.

관리대상 잠금, 활성 출금 UNIQUE와 지연 예산 검증으로 충당·환급의 동시 초과를 방지합니다. `PAYMENT_REFUND_EXCEEDS_AVAILABLE`은 잔액 초과, `PAYMENT_REFUND_CONFLICT`는 원본·분류 충돌, `PAYMENT_REFUND_ACTIVE`는 환급 연결이 남은 입금 취소입니다. 환급을 취소하기 전 원입금 취소·원본 삭제·비용/이체 중복 확정을 차단합니다.

조회 시 Banking Workspace의 `row.expense`는 `category=관리비 환급, accountCode=102, accountName=미수금, accountResolved=true, refundPaymentId=원입금UUID, refundUnitLabel=원입금의 세대 표시명, refundPayer=원입금자`로 지출 내역에 표시하는 투영입니다. 환급 대상은 저장한 원입금 ID로 조회하며 출금 적요에서 이름·세대를 추정하지 않습니다. `refundUnitLabel`, `refundPayer`는 일반 지출이면 null이며, 이전 응답에서는 생략될 수 있습니다. 실제 Expense 비용과 구분하며 손익 비용·분류 확인 후보에서 제외합니다. Payment Ledger에는 ACTIVE `refunds` 배열을 추가합니다. 미수·선입금 잔액은 해당 기준일까지 환급한 금액을 제외하고, 102 원장은 실제 환급일에 양수 반제 행을 표시합니다. 은행 잔액은 원본 출금을 한 번만 반영하며 동별 보유금에는 원입금의 확정 당시 귀속 동에서 차감합니다.
