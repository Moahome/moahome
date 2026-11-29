# 차량 저장·트랜잭션

업무 정책은 [도메인 규칙](../../docs/domain/domainRules.md#주민-차량-관리), 요청·오류·재시도 계약은 [차량 API](../../docs/api/vehicleManagementApi.md), 컬럼·제약은 [ERD](../../docs/domain/erd.md#주민-차량-저장)를 기준으로 합니다. 주민 차량과 날짜·일수 기반 방문 차량의 관리자 백엔드를 포함하며 화면의 초안·재시도·날짜 갱신은 [Client 설계](../../client/docs/vehicleManagement.md#방문-차량-화면)를 참조합니다. 주민 신청 승인은 포함하지 않습니다.

## 저장 경계

`vehicle` 도메인의 Controller → ResidentVehicleService → JPA Repository 계층을 사용합니다. 원본 `resident_vehicles`와 멱등·처리 기록 `resident_vehicle_commands`를 PostgreSQL에 저장합니다. Redis와 신규 외부 연동은 사용하지 않습니다.

차량번호·메모는 기존 `PaymentTextSecurity`의 AES-GCM과 관리계좌 보안 설정을 재사용합니다. 차량번호 HMAC은 같은 대상의 등록 중 중복 비교에만 사용하며 외부 응답에 포함하지 않습니다. 기존 키 보관·복호화 운영 기준을 따릅니다. 별도 차량 비밀 키를 만들지 않습니다.

선택 주민은 주민 ID 대신 **당시 unit_residents 관계 ID**를 저장합니다. 관계의 관리대상·세대가 차량과 같은지 복합 FK로 보장합니다. 주민 이동·명부 삭제 시 원본 차량을 수정하지 않고 조회에서 관계의 현재 유효 여부를 판단합니다. 새 입주자·새 관계에 자동 재연결하지 않습니다. 연락처는 복사하거나 복호화하지 않습니다. 목록 페이지의 세대·동·관계·주민을 일괄 조회합니다.

## 변경 순서와 경합

1. 현재 관리자 접근을 확인합니다.
2. 기존 `PropertyRepository.findForUnitUpdate`로 관리대상 행을 잠급니다. 세대·주민 변경과 같은 잠금 순서를 사용합니다.
3. 대기 중 권한이 회수될 수 있어 잠금 획득 후 권한을 다시 확인합니다.
4. 작업 ID의 기존 기록을 확인합니다. 재시도면 요청 일치 검증 후 원래 적용 버전과 현재 차량을 반환합니다.
5. 최초 요청은 현재 소속·번호 중복·원본 버전을 확인하고 Entity의 정정·해제 메서드를 호출합니다.
6. 차량과 작업 기록을 같은 트랜잭션으로 저장합니다. 응답 조립 실패도 트랜잭션 커밋 전에 발생하면 함께 롤백됩니다.

관리대상 잠금은 같은 대상의 변경을 직렬화합니다. DB 부분 UNIQUE는 등록 중 번호 중복을 추가 방어합니다. 작업 ID PK는 다른 관리대상에서 같은 키가 경합해도 한 작업만 남깁니다. 다른 관리대상의 같은 차량번호는 허용합니다.

정규 본문은 각 값의 길이를 붙여 null·빈값·내부 공백을 구분한 뒤 SHA-256과 용도 접두사를 포함한 기존 HMAC으로 지문화합니다. 감사 기록에 번호·메모·주민 이름의 원문 스냅샷을 남기지 않습니다. 변경자·작업 종류·적용 버전·시각만 보존하므로 과거 원문의 복원·변경 전후 비교 기능은 제공하지 않습니다.

## Migration과 검증

`V20261129022806__create_resident_vehicles.sql`은 새 테이블 2개와 기존 관계의 참조용 UNIQUE를 추가합니다. 기존 세대·주민 값은 변경하지 않습니다. 운영 적용은 [배포 규칙](../../docs/operations/deploymentRules.md)의 Migration 선행 이력·잠금 점검을 별도로 수행합니다. 신규 UNIQUE 구성 중 기존 관계 테이블 잠금이 발생할 수 있으므로 실제 크기·적용 시간을 사전 점검합니다.

`ResidentVehiclePersistenceTest`는 일회성 PostgreSQL에서 전체 Migration·JPA 매핑, 이전 스키마 업그레이드와 원본 보존, 권한·소속 검증, DB 유일·복합 FK, 동시 등록·정정, 동일 키 재시도, 롤백 후 재시도와 응답 유실 후 후속 상태 반환을 검증합니다. Entity 상태 전이와 HTTP 검증은 별도 단위·MVC 테스트로 확인합니다. 개발 DB 자동 적용이나 개발 서버 기동 성공을 이 테스트의 결과로 간주하지 않습니다.

## 방문 차량

공개 동작과 기간 기준은 [방문 차량 계약](../../docs/api/vehicleManagementApi.md#방문-차량-날짜와-허용-일수)을 따릅니다. `VisitorVehicleService`가 `visitor_vehicles`와 `visitor_vehicle_commands`를 같은 트랜잭션으로 관리합니다. 방문 화면의 연결·입력 수명은 Client 설계에서 관리합니다.

### 공통 처리와 기간 계산

`VehicleWriteAccess`로 주민·방문 차량의 관리대상 잠금·권한 재검사·현재 세대 검증을 공유합니다. 외부 서비스에서 열린 트랜잭션을 요구하며 현재 세대·주민 변경과 같은 property 행 잠금을 사용합니다. 주민 차량의 선택 주민 관계 검증은 기존 서비스에 남깁니다.

`VehicleRequestFingerprint`는 길이 프레이밍·SHA-256·HMAC을 공유합니다. 주민 차량의 기존 `resident-vehicle-command` 지문 형식·접두사와 재시도 결과는 유지하고 방문은 `visitor-vehicle-command`로 구분합니다. 두 종류의 명령 저장소·키 범위는 별도입니다. 번호·메모 암호화는 기존 PaymentTextSecurity와 키 설정을 재사용합니다.

`VisitPeriod`는 LocalDate 시작일과 일수만 관리합니다. API의 마지막 허용일·startsAt·expiresAt는 Asia/Seoul 날짜 경계에서 계산합니다. 원본에는 시작일·총 일수만 저장하고 만료 상태·종료 날짜를 중복 저장하지 않습니다. 목록은 Clock을 한 번 읽어 얻은 한국 날짜를 native 목록·건수 SQL과 응답 상태 계산에 함께 전달합니다. 만료를 위한 Redis TTL·배치·원본 UPDATE는 없습니다.

새 등록은 작업 기록 조회 뒤에 시작일 기본값을 확정합니다. 따라서 오늘을 생략한 등록의 응답을 잃고 다음 날 재시도해도 기존 시작일을 바꾸지 않습니다. 연장도 기대 버전·제출 추가 일수의 지문을 먼저 조회하여 같은 명령을 다시 더하지 않습니다. 성공 작업의 재시도에는 최초 적용 revision과 현재 차량·상태를 반환합니다.

### 구간 중복과 무결성

정상 API 변경은 property 잠금 → 기존 작업 확인 → 버전·현재 소속·날짜 구간 검사 → 원본 flush → 기간 변경 명령 기록 순서입니다. 원본·명령·응답 조립 중 실패하면 함께 롤백됩니다. 만료·해제 원본을 새 요청으로 정정·연장·해제하지 않습니다. 해제는 유효하지 않은 기존 세대에서도 허용하며 세대·주민 원본은 변경하지 않습니다.

서비스의 overlap 조회 외에도 `visitor_vehicles_period_exclusion`이 DB에서 같은 property·정규 번호 HMAC의 `daterange(start_date,start_date+allowed_days,'[)')` 겹침을 차단합니다. WHERE released_at IS NULL 조건으로 해제 후 새 방문을 허용합니다. 인접한 기간은 허용하고 과거 미해제 방문의 당시 기간은 보존합니다. 주민 차량 원본과는 별도 제약입니다.

명령 기록은 기간 변경 전후, 처리자·시각·작업·revision만 보존하며 번호·메모의 원문 스냅샷은 남기지 않습니다. 만료 판정만으로 명령·revision을 생성하지 않습니다.

### Migration 적용 전제와 검증

`V20261129033123__create_visitor_vehicles.sql`은 `btree_gist`를 public 스키마에 설치하고 새 테이블 2개·배제 제약·조회 인덱스를 추가합니다. 기존 테이블 값·기존 주민 차량 제약·적용된 Migration은 변경하지 않습니다. UUID/text 연산자 클래스를 public으로 명시해 격리 스키마 업그레이드에서도 동일하게 동작합니다.

운영·공유 DB 적용 전에는 [배포 규칙](../../docs/operations/deploymentRules.md)에 따라 선행 Migration 이력과 함께 다음을 점검합니다. 이번 작업은 이 운영 점검을 수행한 것으로 보고하지 않습니다.

- 대상 PostgreSQL에 btree_gist 확장이 제공되는지, 기존 설치 스키마가 public인지 확인합니다.
- 최초 설치를 실행할 Migration 계정의 DB CREATE·public 생성 권한을 확인합니다. 권한이 없으면 운영 DB 관리 절차로 확장을 준비한 뒤 Migration을 적용합니다. 앱에서 권한을 우회하지 않습니다.
- 새 테이블·인덱스이므로 기존 업무 데이터 보정은 없지만 확장 설치·DDL 잠금과 배포 시간을 확인합니다.

`VisitorVehiclePersistenceTest`는 임시 PostgreSQL에서 KST 자정·미래 예약·기본 오늘의 늦은 재시도, 만료·해제 불변성, 현재 소속·두 관리자 역할·타 대상 차단, 기간 경합·멱등성·롤백을 검증합니다. property 잠금을 사용하지 않는 동시 SQL 삽입도 배제 제약으로 하나만 성공하는지 확인합니다. 기존 주민 차량 스키마에서 업그레이드와 기존 행 보존, JPA validate·전체 Migration을 검증합니다. Entity 날짜·상태와 HTTP 입력·응답·Bearer 인증은 단위·MVC·Security 통합 테스트로 확인합니다. 실제 개발 DB 적용·기동 검증은 별도입니다.


### 개발 서버 반영 후속 확인 (2026-11-29)

방문 API가 없는 이전 실행 상태를 확인한 뒤, 새로 기동된 서버의 방문 차량 OpenAPI 경로·HTTP 200과 health UP을 확인했습니다. 공유 개발 DB는 방문 Migration 버전 `20261129033123`까지 Flyway 86개 검증·JPA 초기화를 통과했습니다. 추가 확인 프로세스의 포트 충돌·종료와 실제 인증 업무 요청의 미검증 범위는 [기동 점검 기록](databaseAudit.md#방문-차량-api-실행-반영-누락-2026-11-29)에 남깁니다.
