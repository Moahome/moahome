# 월별 정산 API

월별 조회·다운로드와 2026-12-05 승인된 월 마감·해제 계약입니다. [도메인 규칙](../domain/domainRules.md#월-마감과-해제-2026-12-05), [Client 월별 정산](../../client/docs/monthlySettlement.md#월-마감), [ERD](../domain/erd.md#12-월마감--통장대사)를 참조합니다.

## 조회 요청

`GET /api/properties/{propertyId}/closing/monthly?month=2026-10`

Bearer 인증과 해당 관리대상의 현재 `ADMIN` / `MANAGER` 권한을 요구합니다. 두 관리자 역할의 업무 권한은 동일하며 주민의 관리자 승격은 별도 계약으로 제한합니다. 응답은 `Cache-Control: no-store`입니다.

| 입력 | 설명 |
| --- | --- |
| `propertyId` | 관리대상 UUID |
| `month` | 선택. `YYYY-MM` 형식, 연도 1000~9999, 월 01~12. 생략하면 서버 한국시간의 현재 월 |
| `reportRevision` | 선택. 같은 달의 기존 `CLOSE` 버전 번호. 생략하면 마감된 달은 현재 확정본, 열려 있는 달은 현재 원천 자료를 반환 |

통장·동 필터는 이번 API에 추가하지 않았습니다. 기존 월별 자료를 전체 범위로 조회합니다.

## 응답

| 필드 | 내용 |
| --- | --- |
| `propertyId` | 요청한 관리대상 ID |
| `month` | 실제 조회한 월 |
| `generatedAt` | 자료를 구성한 시각. 확정본에서는 당시 자료 기준시각을 유지하고 처리 시각은 `closing.history[].actedAt`으로 제공 |
| `banking` | [통장 Workspace](bankingManagement.md)의 기존 응답 구조. `rows`만 선택 월의 실제 거래로 제한 |
| `balances` | [동별 잔고 응답](bankingManagement.md#동별-잔고외부-회수-api)의 선택 월·전체 통장 조회 결과. 외부 부담금 원천은 잔고·정산과 같은 누적 범위이며 월별 표시·집계에서 지출월을 제한 |
| `payments` | [입금 관리 Workspace](paymentApi.md)의 누적 원장. 이월·선입금 계산을 위해 이전 월 자료도 유지 |
| `closing` | 현재 상태 번호 `revision`, 직접 마감한 달 `closed`, 이전 이월 범위까지 포함한 잠금 `locked`, ADMIN 여부 `canManage`, 선택 월의 전환 가능 여부 `canClose`·`canReopen`, 최근 마감 월 `latestClosedMonth`, 반환한 확정본 `reportRevision`, 차단 조건 `checks[]`, 이력 `history[]` |

`checks[]`에는 점검 `code`·`count`·`blocking`을 반환합니다. `history[]`는 최신순이며 `revision`, `action`, `actorName`, `actedAt`, `reason`을 포함합니다. 확정본 지정 시에도 이력과 권한은 현재 상태로 반환합니다. 존재하지 않는 확정본은 `404 SETTLEMENT_REPORT_NOT_FOUND`입니다.

## 마감과 해제 요청

`POST /api/properties/{propertyId}/closing/monthly/{month}/actions`

같은 관리대상의 현재 `ADMIN`만 실행합니다. 본문은 `requestId` UUID, `action` (`CLOSE` / `REOPEN`), 조회한 상태 `revision`을 받습니다. `REOPEN`은 공백을 제외한 `reason`이 필수이며 최대 500자입니다. 성공 응답은 저장된 `revision`과 `action`입니다. 상태·보고서는 조회 API에서 확인합니다.

같은 관리대상·처리자·요청 ID로 같은 월·동작·이전 상태 번호·정규화한 사유를 다시 보내면 최초 처리 번호를 반환합니다. 같은 키의 다른 요청은 `409 SETTLEMENT_REQUEST_CONFLICT`, 달의 최신 상태와 다른 번호는 `409 SETTLEMENT_STATE_CHANGED`, 현재 월·순서·상태에 맞지 않는 동작은 `409 SETTLEMENT_CLOSE_UNAVAILABLE` 또는 `SETTLEMENT_REOPEN_UNAVAILABLE`입니다. 원천 재점검이 실패하면 `409 SETTLEMENT_CHECK_FAILED`를 반환하며 저장하지 않습니다. 응답을 받지 못했으면 같은 본문과 요청 ID로 재시도합니다. 마감 이후 원천 업무에서 잠긴 자료를 바꾸면 `409 SETTLEMENT_PERIOD_LOCKED`를 반환합니다. 실패한 요청의 상태 변경은 커밋되지 않습니다.

세 원천 조회는 동일한 읽기 스냅샷으로 묶습니다. 원천 중 하나가 실패하면 부분 응답을 반환하지 않습니다. 금액은 기존 계약대로 정수 문자열을 사용하고 Client 계산과 Excel·PDF에서도 정밀도를 보존합니다. 응답은 기존 Workspace 구조를 재사용하며 주민 연락처·계좌번호 원문을 새 필드로 추가하지 않습니다.

보고서의 수납·미납은 기존 월별 수납 화면의 조회 대상과 계산을 재사용합니다. 실제 입금과 청구 충당, 통장 출금 전액과 동별 부담액, 통장 장부 잔액과 동별 보유금은 별도 지표입니다. 현재 통장 금액은 balances.accounts[].calculatedBalance를 사용하며 은행 확인 금액·확인일은 화면·파일에 노출하지 않습니다. 은행 확인 여부나 차액으로 정산 확인 필요를 만들지 않습니다. 화면·파일에 적용하는 표시와 점검은 [구현 범위](../domain/domainRules.md#월별-정산-조회-구현)를 참조합니다.

## 오류와 재조회

기존 업무 API의 오류 응답 `{code,message}`를 재사용합니다.

| 상태 | 주요 코드 | 처리 |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | 잘못된 월·UUID 등 입력 확인 |
| 401 | 기존 인증 오류 | 로그인·세션 복원 처리 |
| 403 | `ACCESS_DENIED`, `ACCOUNT_UNAVAILABLE` | 관리 권한·이용 가능 계정 확인 |
| 409 | `OPENING_BALANCE_REQUIRED` 등 기존 원천 업무 오류 | 관리 시작·원천 자료 확인 |
| 503 | `PAYMENT_SERVICE_UNAVAILABLE` | 저장소 장애 안내와 재시도 |
| 500 | 기존 공통 업무 오류 | 내부 오류 원문 없이 재시도 안내 |

Client는 관리대상·조회 월·자료형·금액을 기존 원천별 검증기로 확인하고, 잘못된 응답을 빈 월이나 0원으로 표시하지 않습니다. 이전 조회 성공 자료가 있어도 새 조회가 실패하면 다운로드를 막습니다.

## 신규 동 인계의 조회 반영 설계 (2026-10-26)

상태: **설계 / 미구현**. [신규 동 인계 정책](../domain/domainRules.md#운영-중-신규-동-추가와-장부-인계-2026-10-26)에 맞춰 기존 `payments`·`balances` 원천을 확장한 뒤 같은 읽기 스냅샷과 종합보고서에 적용합니다. 인계 입력은 기존 원천 업무가 담당합니다.

신규 동 인계 전 월은 그 동의 인계 잔액을 기존 동 합계에 소급 반영하지 않고, 인계한 월은 인계 금액을 실제 입금·신규 부과와 구분해서 표시해야 합니다. 잔고를 나중 날짜로 확인한 경우에는 계산 가능한 구간과 확인 필요 구간을 원천 응답으로 구분할 수 있어야 합니다. 화면·Excel·PDF·PNG는 같은 시점·미확인 판정을 사용하며 미확인을 0원으로 보완하지 않습니다.

필요한 원천 메타데이터와 응답 변경은 [통장 계약 설계](bankingManagement.md#신규-동-통장-선택보유금-인계-계약-설계-2026-10-26)와 수납 계약에서 구체화합니다. 이 절의 추가로 기존 API가 동별 인계를 지원하게 된 것은 아닙니다.

## 다운로드와 변경 경계

월별 정산의 Excel·PDF·이미지(PNG)는 이 API의 성공한 동일 응답에서 생성하는 **관리대상 전체 월별 종합보고서**입니다. 요약·점검·통장 확인·동별 보유금·수납/미납·실제 통장 입출금·외부 부담금을 포함하며 화면 검색·페이징은 적용하지 않습니다. 외부 부담금은 `balances.externals` 중 지출일이 선택 월인 내역만 목록·합계·점검·파일에 포함합니다. 응답 구조의 누적 내역이나 기존 잔고·정산 API의 회수 범위를 변경하지 않습니다. 세부 서식은 [Client 설계](../../client/docs/monthlySettlement.md#excelpdf-자료-범위)를 따릅니다.

기존 `balances.entries` 기반 동별 입출금·거래 후 잔액 명세와 동·계좌 선택은 [잔고·정산 다운로드](../../client/docs/bankingManagement.md#동별-입출금-명세-다운로드)로 옮겼습니다. 해당 화면은 기존 통장 Workspace의 계좌 기간 메타데이터와 잔고 API를 사용합니다. 통장별 기초·월말 잔액은 기존 `buildings.accountBalances`를 재사용하고 그 필드가 없는 구 응답만 계좌별 기존 잔고 API로 확인합니다.

확정 이후 화면과 Excel·PDF·PNG는 한 버전의 보존 자료를 사용합니다. 해제하면 현재 원천 조회를 다시 제공하고 이미 확정한 버전은 이력에서 지정할 수 있습니다. 정식 전표를 기록하는 API는 별도 후속 범위입니다.


## 당월 수납 표시 최종 정정 (2026-11-01)

[선입금 월별 표시 규칙](../domain/domainRules.md#선입금의-월별-수납-표시-기준-2026-11-01-최종-정정)에 따라 요약의 청구 납부반영액·당월 청구 미수금은 해당 월 신규 청구 집합으로 계산합니다. 이전 선입금 충당도 그달 납부이며 대시보드·월별 수납과 같은 공개 계산을 사용합니다. 누적 원장·실제 통장 입금·응답 구조는 보존합니다. 화면과 종합보고서 요약에 동일하게 적용합니다.
