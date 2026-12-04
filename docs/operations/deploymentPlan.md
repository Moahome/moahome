# 초기 운영 배포 계획

기준일: 2026-10-31. 본인 빌라에서 사용할 모아홈의 초기 운영 환경, 구축 순서와 실제 진행 상태를 정리합니다.

구축안과 실제 완료 상태를 구분합니다. 2026-10-31 초기 배포 01~14번을 완료했으며, 사용자 확인과 직접 검증한 근거는 [비용과 실제 진행 상태](#9-비용과-실제-진행-상태)에 기록합니다. 15번 백업·복구·운영 점검은 남아 있습니다. 로컬 실행은 [개발 환경 가이드](../development/developmentGuide.md), 인증은 [JWT 인증 설계](../development/securityDesign.md), 업무 데이터와 저장 구조는 [도메인 규칙](../domain/domainRules.md)·[ERD](../domain/erd.md)를 따릅니다.

## 1. 운영 목적과 구성

사용자는 우선 본인 빌라에서 무보수로 사용하며 실제 주민 정보와 관리비·거래내역을 저장합니다. 현재 다른 관리소장에게 판매하거나 서비스 이용료를 받을 계획은 없습니다.

사용자와 정한 초기 구성은 Lightsail 4GB, RDS PostgreSQL, Docker Redis, GitHub Actions입니다. 웹 서버는 Nginx를 사용합니다. 아래 세부 사양과 절차는 이 구성을 구체화한 초기 구현안이며 업무 정책을 추가로 확정하지 않습니다.

| 영역 | 초기 구축안 |
| --- | --- |
| AWS 리전 | 서울 `ap-northeast-2` |
| API 서버 | Lightsail Ubuntu LTS, RAM 4GB, 고정 공인 IPv4 |
| 백엔드 | Java 21·Spring Boot, Docker 컨테이너 |
| DB | RDS PostgreSQL 17, Single-AZ, `db.t4g.micro`·gp3 20GiB부터 검토 |
| Redis | Lightsail 내부 Redis 8 컨테이너, 영속 볼륨·AOF |
| 웹 서버 | Nginx Open Source 컨테이너, HTTPS 종료·API 프록시 |
| 인증서 | Let's Encrypt·Certbot, 자동 갱신·Nginx 재적용 |
| 프론트 | Vercel 별도 배포, Hobby를 우선 검토 |
| 빌드·배포 | GitHub Actions·GHCR·Docker Compose |
| 백업 | RDS 자동 백업 14일, Lightsail 자동 스냅샷. 2026-12-04 사용자 지정으로 배포 전 RDS 수동 스냅샷은 생성하지 않음 |
| 파일 저장소 | 영구 보관 기능이 필요해질 때 비공개 S3 검토 |

RDS 인스턴스 사양과 엔진 버전은 서울 리전의 실제 제공 여부를 확인하고 부하를 측정해 조정합니다. Single-AZ DB와 Lightsail 1대는 단일 장애 지점이 있는 구성입니다. 계획된 배포 중 짧은 서비스 중단을 허용하는 초기 구현안으로 두며 무중단 배포나 자동 장애 전환이 구현됐다고 기록하지 않습니다.

향후 애플리케이션 서버 교체를 위한 초기 준비 항목·데이터 이전·전환·복구 절차는 [Lightsail → EC2 이관 계획](ec2MigrationPlan.md)을 따릅니다. 이관 대상 사양과 시점은 부하를 측정한 뒤 정하며 EC2 구성이 이미 구축됐다는 의미는 아닙니다.

Vercel Hobby의 검토 근거는 개인·비상업적 사용 목적입니다. 주민 데이터의 양이나 낮은 접속량만으로 이용 가능 여부를 판단하지 않으며, 무료 제공만으로 공식 이용 조건 충족을 확정하지 않습니다. 향후 이용 목적·범위가 바뀌면 [Vercel 공식 이용 기준](https://vercel.com/docs/limits/fair-use-guidelines#commercial-usage)을 다시 확인합니다.

## 2. 접속 구조와 네트워크

2026-10-30 사용자가 `villamoa.kr` 도메인 구매를 완료했다고 확인했습니다. 2026-10-31 가비아 DNS에서 API 주소를 Lightsail에 연결하고 웹 대표 주소를 Vercel에 연결했습니다. 웹·API HTTPS 응답은 직접 확인했고, 실제 카카오 로그인과 서비스 검증은 사용자가 완료했다고 확인했습니다. 세부 근거와 남은 작업은 [실제 진행 상태](#9-비용과-실제-진행-상태)를 따릅니다.

| 용도 | 주소 | 적용 방향 |
| --- | --- | --- |
| 구매 도메인·웹 대표 주소 | `https://villamoa.kr` | Vercel의 Client 프로젝트에 연결 |
| API 주소 | `https://api.villamoa.kr` | Lightsail 고정 공인 IPv4 → Nginx → Spring Boot |
| 선택 웹 별칭 | `https://www.villamoa.kr` | 사용할 경우 Vercel에 추가하고 대표 주소로 리다이렉트 |

DNS는 현재 사용 중인 가비아 DNS 관리툴에서 설정합니다. 아래 표는 연결 대상의 기준입니다. Vercel의 실제 레코드 값은 해당 프로젝트의 Domains 화면에서 확인하고, API는 Lightsail에 연결한 고정 공인 IPv4를 사용합니다.

| 이름 | 종류 | 연결할 값 |
| --- | --- | --- |
| `@` 또는 루트 | A | Vercel 프로젝트의 Domains 화면이 안내하는 실제 값 |
| `api` | A | 생성 후 확인한 Lightsail 고정 공인 IPv4 |
| `www` — 별칭 사용 시 | CNAME | Vercel 프로젝트가 안내하는 해당 도메인의 실제 값 |

Vercel에 `villamoa.kr`을 추가한 뒤 안내된 DNS 값과 도메인·인증서 상태를 확인합니다. `www`를 사용하면 별도로 추가하고 대표 주소로 리다이렉트합니다. 프론트의 HTTPS는 Vercel에서 확인하고, API의 HTTPS는 아래 Nginx·Certbot 절차로 별도 준비합니다. API에 IPv6를 연결할 때는 서버·방화벽·인증 경로를 함께 검증한 뒤 AAAA 레코드를 추가합니다. [Vercel 도메인 연결 안내](https://vercel.com/docs/domains/working-with-domains/add-a-domain)

```text
사용자 브라우저
  ├─ HTTPS villamoa.kr → Vercel / Next.js
  └─ HTTPS api.villamoa.kr → Lightsail 고정 공인 IP
                              └─ Nginx :443
                                  └─ Spring Boot :8080 (Docker 내부)
                                      ├─ Redis :6379 (Docker 내부)
                                      └─ RDS PostgreSQL :5432
                                         (VPC Peering·TLS)
```

- 웹과 API는 같은 도메인 아래 HTTPS로 구성해 기존 동일 사이트 쿠키 인증을 유지합니다. 쿠키·CORS·CSRF의 세부 기준은 [인증 설계](../development/securityDesign.md#3-웹-토큰-전달)를 참조합니다.
- Lightsail은 TCP 80·443만 전체에 공개하고 SSH 22는 운영자 IP로 제한합니다. IPv6를 사용하면 방화벽과 DNS도 같은 기준으로 설정합니다.
- Spring Boot 8080과 Redis 6379는 호스트 공개 포트에 바인딩하지 않습니다.
- RDS는 Public access를 `No`로 설정하고, 같은 서울 리전의 기본 VPC에 둡니다. Lightsail의 기본 VPC 피어링은 해당 리전의 기본 VPC를 대상으로 합니다.
- RDS 보안 그룹은 Lightsail 사설 IPv4 `/32`에서 오는 5432 연결만 허용합니다. 피어링 상태와 DB 서브넷의 반환 경로를 함께 확인하고 서버 교체 시 사설 IP 규칙을 갱신합니다.
- DB는 실제 RDS 엔드포인트와 공식 CA 번들로 `sslmode=verify-full` 연결을 검증합니다. CA 파일은 API 컨테이너에 읽기 전용으로 제공합니다.

계정 보안은 루트 MFA와 별도 일상 작업 계정을 사용하고 루트 액세스 키를 생성하지 않습니다. AWS 예산 알림을 설정하되 알림 금액을 청구 상한이나 자동 중단 기능으로 설명하지 않습니다.

## 3. Nginx와 HTTPS 인증서

Nginx가 외부 HTTPS를 받아 Docker 내부의 API로 전달합니다. 인증서는 Certbot으로 발급·자동 갱신하고, 갱신된 인증서를 Nginx에 반영하는 작업까지 구축 범위에 포함합니다.

초기 구현안은 Nginx를 Compose로 실행하고 Certbot은 Ubuntu 호스트에서 실행하는 방식입니다. 컨테이너 Nginx에는 Certbot의 `--nginx` 자동 편집 기능 대신 `webroot` 방식을 사용합니다.

1. `api.villamoa.kr`의 A 레코드를 Lightsail 고정 IP에 연결하고 외부 DNS 해석과 HTTP 80 접근을 확인합니다. HTTP-01 인증 요청이 이 서버의 challenge 경로에 도달해야 합니다. [Let's Encrypt 인증 방식](https://letsencrypt.org/docs/challenge-types/#http-01-challenge)
2. Nginx를 HTTP 설정으로 먼저 실행해 `/.well-known/acme-challenge/` 경로를 제공합니다. 최초 발급 전에는 아직 없는 인증서 파일을 HTTPS 설정에서 참조하지 않습니다.
3. 호스트 Certbot과 Nginx 컨테이너에 같은 인증용 웹 디렉터리를 연결하고, Certbot의 `webroot` 방식으로 도메인 인증과 인증서 발급을 수행합니다.
4. Nginx에 `/etc/letsencrypt` 전체를 읽기 전용으로 연결합니다. `live` 아래 파일이 `archive`를 참조하므로 개별 인증서 파일만 마운트하지 않습니다.
5. Nginx 설정 검사 후 HTTPS를 활성화합니다. 인증용 경로를 유지하며 일반 HTTP 요청은 HTTPS로 전환합니다.
6. 모아홈 전용 Certbot 갱신 타이머와 갱신 성공 후 실행할 deploy hook을 구성합니다. 전용 타이머를 활성화한 뒤 패키지 기본 `certbot.timer`를 비활성화해 갱신 확인 경로를 하나로 관리합니다. Hook은 Nginx 설정 검사 후 인증서를 다시 읽도록 reload합니다. 실행 명령과 시간대는 [Server 배포 가이드](../../server/docs/deploymentGuide.md#5-nginx-최초-인증서와-자동-갱신)를 따릅니다.
7. 갱신 모의 실행, hook 실행, 실제 제공 인증서의 유효기간을 각각 확인합니다. 인증서 발급·갱신 실패를 관측합니다.

API 컨테이너 교체 후에도 Nginx가 새 API 주소로 연결되는지 확인합니다. Nginx의 요청 크기·대기시간은 현재 파일 업로드·API 제한과 맞추고, 인증 응답과 개인정보 응답을 프록시 캐시에 저장하지 않습니다.

## 4. 운영 설정과 비밀값

로컬 개발 전용 `application.yml` 등은 Git 추적에서 제외하고, 공통 `application.properties`와 운영 `application-prod.properties`는 저장소에 포함합니다. GitHub의 새 체크아웃에 로컬 개발 설정이 있다고 가정하지 않습니다. 실제 비밀값은 운영 환경에서 주입합니다. `SPRING_PROFILES_ACTIVE=prod` 지정만으로 운영 환경변수까지 준비됐다고 판단하지 않습니다.

| 설정 영역 | 적용 방향 |
| --- | --- |
| DB 연결 | `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` |
| Redis 연결 | `SPRING_DATA_REDIS_HOST=redis`, `SPRING_DATA_REDIS_PORT=6379` |
| Nginx·API 인증서 도메인 | `.deploy.env`의 `API_DOMAIN=api.villamoa.kr` |
| 웹 주소 | `NEXT_PUBLIC_HOST=https://villamoa.kr` |
| API 주소 | `NEXT_PUBLIC_API_HOST=https://api.villamoa.kr` |
| 운영 웹 Origin | `WEB_ALLOWED_ORIGINS=https://villamoa.kr` |
| 카카오 → Server 콜백 | `KAKAO_REDIRECT_URI=https://api.villamoa.kr/login/oauth2/code/kakao` |
| Server → Client 로그인 완료 | `WEB_LOGIN_SUCCESS_URI=https://villamoa.kr/login/callback` |
| 인증·암호화 | [개발 가이드의 Server 환경변수](../development/developmentGuide.md#server-환경변수)를 기준으로 운영 설정에 연결 |
| Profile·문서 | `prod` 명시, 운영 OpenAPI 비활성화, HTTPS용 쿠키 설정 |
| 스키마 변경 | Flyway 사용, JPA `ddl-auto=validate` 또는 `none`, 운영 `update`·`create` 금지 |

`NEXT_PUBLIC_API_BASE_URL`은 현재 Client에서 읽지 않으므로 사용하지 않습니다. `NEXT_PUBLIC_` 값에는 공개 URL만 넣으며 변경 후 프론트를 다시 빌드합니다. 카카오 콜백과 Client 로그인 복귀 주소는 기존 [설정 계약](../development/developmentGuide.md#카카오-로그인-설정)을 따라 실제 도메인으로 연결합니다.

이 표는 운영 환경에 입력할 값입니다. 로컬 개발은 기존 `localhost`, CI 빌드 검증은 `example.test` 주소를 사용합니다. Vercel 운영 환경변수·서버 환경 파일·카카오디벨로퍼스에는 위 운영 값을 별도로 입력해야 합니다. 카카오에는 위 Server 콜백을 Redirect URI로 정확히 등록하고, 웹 로그인 완료 주소와 구분합니다. 기본 웹 Origin은 대표 주소 하나이며 별칭·미리보기 배포 주소의 로그인 허용 여부는 별도 검토합니다.

DB 마스터 계정과 앱 계정을 분리합니다. 초기에는 앱 시작 시 Flyway를 실행하므로 신규 스키마 생성·변경에 필요한 권한과 기존 객체 소유권을 함께 검증합니다. Migration 전용 계정까지 분리할 때는 Flyway 연결과 앱 실행 권한도 분리하며 DML 권한만 준 계정으로 Migration이 실행된다고 가정하지 않습니다.

실제 환경 파일은 서버에서 접근 권한을 제한하고 Git·이미지·빌드 로그에 포함하지 않습니다. Docker 빌드 컨텍스트에서 `.env`뿐 아니라 추적 제외된 로컬 설정·키 파일도 제외합니다. 암호화 키는 배포마다 다시 생성하지 않고, DB 복원에 필요한 기존 키를 서버와 별도의 보호된 위치에도 보관합니다.

## 5. Redis 운영안

Redis는 단순 캐시가 아니라 로그인 세션·OAuth 임시 상태·초대 인증값을 저장합니다. 업무 출처와 Redis의 역할은 [ERD](../domain/erd.md#초대-인증의-redis-이전-설계-2026-10-25), 유실 시 기존 처리는 [Server 설계](../../server/docs/memberManagement.md#설정과-운영-확인-필요)를 참조합니다.

- 현재 개발 구성과 같은 Redis 8을 기준으로 검증한 이미지 버전을 고정합니다.
- 영속 볼륨에 AOF를 기록하며 초기 동기화 방식은 `appendfsync everysec`로 잡습니다. 비정상 종료 시 최근 쓰기가 유실될 수 있고 AOF가 별도 백업이나 고가용성을 대신하지는 않습니다.
- 인증 키가 메모리 부족으로 임의 축출되지 않도록 `noeviction`을 사용합니다. `maxmemory`는 컨테이너 한도보다 작게 설정하고 AOF 처리·프로세스 오버헤드의 여유를 둡니다. 메모리 부족으로 쓰기가 거부되는 상황도 감시합니다.
- 서버 외부에 Redis를 공개하지 않고 앱만 연결하도록 구성합니다. API 배포 과정에서 Redis 컨테이너를 매번 재생성하거나 전체 볼륨을 삭제하지 않습니다.
- Redis 유실 시 기존 세션은 재로그인하고, 미사용 초대 코드는 명시적으로 재발급합니다. DB에 남은 해시만으로 Redis 검증을 우회하지 않습니다.
- 과거 Redis 백업의 세션을 무조건 복원하지 않습니다. 로그아웃·토큰 교체 상태가 되돌아갈 수 있으므로 장애 복구에서는 현재 인증 상태의 신뢰성을 확인하고, 확인할 수 없으면 세션을 무효화합니다.

## 6. GitHub Actions와 배포 흐름

최초·후속 배포의 실행 순서와 Migration 사전 점검·장애 대응은 [운영 배포 규칙](deploymentRules.md)을 따릅니다. 양쪽 변경은 백엔드 정상 확인 후 프론트엔드를 공개하며, 아래 워크플로가 이 순서를 자동으로 보장하는 것은 아닙니다.

초기 구현안은 **PR 자동 검증 → main 병합 후 이미지 게시 → 운영자가 서버에서 배포**입니다. SSH를 운영자 IP로 제한한 상태를 유지합니다. 이 단계는 자동 CI·이미지 게시와 수동 운영 배포로 구분하며, 서버 배포까지 자동화됐다고 기록하지 않습니다.

| 시점 | 수행할 작업 |
| --- | --- |
| Client PR | ESLint·TypeScript·빌드와 관련 테스트 |
| Server PR | JDK 21·PostgreSQL 17 이상·Redis 실행 환경 준비 후 Gradle 테스트·빌드 |
| main 병합 | 검증 통과 후 변경 영역의 배포 산출물 생성. Server 이미지는 GHCR에 커밋 SHA 태그로 게시 |
| API 배포·검증 | 운영자가 제한된 SSH로 접속해 DB 이력·선행 Migration·이미지·배포 설정을 점검한 뒤 API 교체. 기존 프론트 동작까지 확인 |
| 프론트 배포 | API 검증 후 Vercel 운영 환경변수로 빌드·배포. GitHub Actions의 Vercel CLI 배포와 Vercel Git 자동 배포의 중복 실행 방지 |
| 배포 확인 | 내부 준비 상태·외부 HTTPS·로그인·관련 업무 동작 확인 |

현재 Server 통합 테스트는 컨테이너 서비스 대신 `redis-server`, `initdb`, `postgres`, `pg_ctl` 프로세스를 직접 실행합니다. 러너에 바이너리와 PATH 또는 지원하는 실행 경로 환경변수를 준비하고, 테스트 전용 설정도 새 체크아웃에서 사용할 수 있게 구성합니다. 개발·운영 DB와 비밀값은 재사용하지 않습니다. 세부 검증 기준은 [Server 규칙](../../server/AGENTS.md#16-test--build), [Client 규칙](../../client/AGENTS.md#9-test--build)을 따릅니다.

일반 GitHub 호스팅 러너에서 운영자 IP만 허용된 SSH로 바로 접속할 수 있다고 가정하지 않습니다. 향후 서버 배포까지 자동화할 때는 배포 전용 접속 경로와 최소 권한을 먼저 구현합니다. 자동화를 위해 SSH를 전체 인터넷에 공개하거나 PR 코드를 운영 서버에서 직접 실행하지 않습니다.

일반 API 배포는 새 이미지를 먼저 내려받고 API 서비스만 교체해 Redis·Nginx의 불필요한 재시작을 피합니다. 배포를 동시에 실행하지 않으며 이전 정상 이미지와 배포 설정을 보관합니다. Nginx·Redis 이미지는 API 배포와 별도로 버전을 올리고 검증합니다.

컨테이너 실행과 API 준비 완료를 구분합니다. Redis healthcheck와 준비 대기, Actuator의 최소 Health 응답을 작성했습니다. 운영 readiness는 DB·Redis·앱 준비 상태를 확인하고 공개 응답에는 상세 정보를 포함하지 않습니다. 로컬 검증과 실제 운영 연동의 구분은 [Server 배포 가이드](../../server/docs/deploymentGuide.md)를 따릅니다. 루트 경로의 401이나 `compose up -d` 성공만으로 배포를 완료 처리하지 않습니다.

Client 워크플로는 `.github/workflows/clientCi.yml`입니다. 기본 검사와 브라우저 테스트는 외부 배포 자격 증명 없이 실행합니다. 구현된 CI 배포 경로를 사용할 때는 Vercel 프로젝트의 Root Directory를 `client`로 지정하고 Git 자동 배포를 끈 뒤, GitHub Repository Variables에 `VERCEL_DEPLOY_ENABLED=true`, `VERCEL_ORG_ID`, `VERCEL_PROJECT_ID`, `production` Environment Secret에 `VERCEL_TOKEN`을 설정합니다. 그러면 main 검증 후 Vercel CLI로 배포합니다. Server CI나 운영 API 검증을 기다리는 의존 관계는 없으므로 [변경 분리·공개 보류 절차](deploymentRules.md#2-현재-배포-경로에서-순서-지키기)를 먼저 확인합니다. production 환경의 공개 URL도 Vercel에 등록합니다. 배포 명령은 저장소 루트에서 실행하며 새 운영 환경변수로 다시 빌드합니다. 이 연결 전에는 Client CI만 수행합니다.

2026-10-31 최초 프론트 배포는 Vercel 화면에서 `Moahome/moahome`의 `main`·`client`를 Import하는 방식으로 수행했습니다. 위 GitHub Actions 배포 경로의 활성화와 Vercel Git 자동 배포 설정은 별도로 확인하지 않았습니다. 최초 배포 성공을 CI 검증 후에만 운영 배포되는 연결까지 확인한 것으로 기록하지 않으며, 후속 배포 전에 두 경로의 중복 실행 여부를 확인합니다.

## 7. 백업·복구와 관측

- RDS 자동 백업은 초기 14일 보존으로 구성합니다. 2026-12-04 사용자 지정으로 배포 전 RDS 수동 스냅샷은 생성하지 않습니다. 자동 백업·PITR의 실제 복원 가능 범위와 스키마 변경의 호환성·잠금·실행시간 및 복구 절차를 확인합니다.
- RDS 복원은 별도 DB 인스턴스에서 검증합니다. 최신 데이터와 격리한 환경에서 업무 자료·암호화 데이터의 조회를 확인한 후 전환 절차를 정합니다.
- 앱 이미지 복구와 DB 복구를 구분합니다. 이전 앱이 새 스키마와 호환되지 않으면 이미지만 되돌리지 않으며, DB를 과거 시점으로 복원하면 그 이후 거래가 유실될 수 있음을 확인합니다.
- Lightsail 자동 스냅샷은 서버 설정 복구용입니다. RDS 백업과 암호화 키 보관을 대체하지 않습니다. 복원한 서버가 운영 DB에 연결돼 자동 부과·쓰기를 시작하지 않도록 격리합니다.
- CPU·메모리·디스크·DB 연결·저장 공간·오류·인증서 만료를 관측합니다. 메모리·디스크 사용률은 기본 Lightsail 지표만으로 수집된다고 가정하지 않고 별도 에이전트 또는 수집 설정을 준비합니다.
- 애플리케이션·Nginx·Docker 로그의 보관량과 회전을 설정합니다. 인증정보·쿠키·초대코드·개인정보 원문·SQL 파라미터가 로그에 남지 않게 합니다.
- 정기 복원 점검을 수행하고 검증용 리소스는 종료 후 정리합니다. 백업 저장량과 복원용 인스턴스도 비용에 포함합니다.

S3 도입만으로 은행 업로드 원본이나 보고서를 영구 저장하도록 업무 정책을 변경하지 않습니다. 현재 주요 Excel·PDF·PNG 출력은 Client에서 수행하므로 모든 파일 생성이 API 서버 부하라고 가정하지 않습니다.

## 8. 구축 순서와 완료 기준

1. AWS 계정 보안·예산 알림을 준비하고 Lightsail 4GB·고정 IP·방화벽을 구성합니다.
2. 비공개 RDS·피어링·보안 그룹을 구성하고 Lightsail에서 TLS 인증서 검증을 포함한 DB 접속을 확인합니다.
3. 비밀값 없는 운영 설정과 테스트 설정을 준비하고 새 체크아웃에서 테스트·운영 이미지 빌드를 검증합니다.
4. Spring Boot·Redis·Nginx의 운영 Compose, Health 확인과 영속 저장을 준비합니다.
5. 도메인·Certbot 최초 인증서 발급·HTTPS 전환·자동 갱신·Nginx 재적용을 검증합니다.
6. Vercel 프론트와 카카오·쿠키·CORS·CSRF를 실제 도메인으로 연결합니다.
7. GitHub Actions의 PR 검증·main 이미지 게시와 운영 배포·이전 버전 복구 절차를 검증합니다.
8. DB 백업·격리 복원·키 복구·지표·로그를 확인하고 실제 사용을 시작합니다.

운영 인수에서는 로그인·재발급·로그아웃, 관리대상별 접근 제한, 세대·주민 등록, 초대, 부과·수납·통장·정산과 파일 출력을 확인합니다. Redis 재시작·유실, API 교체, 잘못된 환경 설정도 확인합니다. 현재 자동 부과는 매시간과 서버 시작 시 누락분을 확인하므로 별도의 월 1회 예제 스케줄러를 추가하지 않고 기존 구현과 중복 방지를 검증합니다.

## 9. 비용과 실제 진행 상태

비용은 서울 리전의 생성 시점 공식 견적을 사용합니다. Lightsail·RDS 컴퓨팅과 스토리지 외에 백업·스냅샷·트래픽·도메인·모니터링·레지스트리·CI 사용량·세금, Vercel 유료 전환 시 비용을 함께 확인합니다. 기존 첨부안의 월 추정치를 확정 청구액이나 비용 상한으로 사용하지 않습니다.

도메인 등록·DNS 관리 업체는 사용자 확인과 네임서버 조회 기준으로 가비아입니다. 구매 금액·갱신일은 확인하지 않았으며, 갱신 비용과 계정 관리 정보는 보호된 운영 기록에 보관합니다.

### 2026-12-05 백엔드 우선 배포·백업 확인

- `dev` 반영 후 `main`의 `2288b22f92512d81b04cd5cdfc8e22eb83133431`을 [Server CI](https://github.com/Moahome/moahome/actions/runs/47359378485)로 검증·배포했습니다. 실행 이미지 digest는 `sha256:7d3c7d2b16107729f2c5af93d12b47983b2394fbe4640ba0d1a0b16f6e11e63b`이며 배포와 정상 이미지 3개 보관 작업이 통과했습니다.
- 운영 DB의 기존 86개 전체 이력과 후보 버전·파일명·Flyway 체크섬·성공 여부를 대조했습니다. `20261130075654`, `20261130083813` 적용 후 88개 전체 이력이 일치하고 모두 성공했습니다. JPA 초기화·정상 기동, 재시작 0회·healthy, 내부/외부 readiness와 미인증 사용자 API의 401을 확인했습니다.
- 프론트 공개를 보류한 상태에서 기존 운영 프론트의 세션 복원·대시보드·월별 수납 조회를 확인했습니다. 운영에서 환급 저장·취소 등 실제 거래를 변경하는 수동 검증이나 새 카카오 로그인은 수행하지 않았습니다. 격리 환경의 서버 전체 테스트 803개·빌드, 배포 안전 조건 검사 33개와 amd64 운영 구성 검사는 통과했습니다.
- 2026-12-04 RDS 콘솔에서 수동 스냅샷 삭제 완료 알림과 새로고침 후 0개를 확인했고, 이번 배포에서 새로 생성하지 않았습니다. 자동 백업의 실제 보존 기간은 **7일**이며 당시 복원 가능 범위는 2026-11-27 23:47~2026-12-04 23:47 KST였습니다. 위 초기 계획의 14일과 실제 설정을 구분하며, 보존 기간 변경이나 별도 DB 복원 시험은 수행하지 않았습니다.

### 2026-10-31 운영 구축·검증 기록

사용자는 아래 01~14번을 모두 완료했고 실제 서비스 검증도 정상 동작했다고 확인했습니다. `직접 확인`은 명령·서버 로그·공개 응답 또는 GitHub 실행 결과로 확인한 범위이며, `사용자 확인`은 대화에서 보고받은 작업·수동 검증 결과입니다. 개별 주민·거래의 입력값이나 비밀값은 기록하지 않습니다.

| 순서 | 작업 | 상태 | 확인 내용과 근거 |
| --- | --- | --- | --- |
| 01 | 배포 준비 코드 커밋 | 완료 | 배포 파일·CI·문서를 main에 반영하고, Wrapper 누락을 `150e99a` 커밋으로 수정·푸시한 사실 직접 확인 |
| 02 | Lightsail 인스턴스 생성 | 완료 | 서울 리전·4GB 구성 사용자 확인. Ubuntu 24.04 LTS와 약 80GB 디스크 직접 확인 |
| 03 | 고정 IP·방화벽 설정 | 완료 | 고정 공인 IPv4 `43.203.59.128` 연결과 HTTP·HTTPS 공개·SSH 제한 설정 사용자 확인. API DNS·SSH·HTTPS 연결 직접 확인 |
| 04 | SSH 접속·서버 업데이트 | 완료 | 사용자 업데이트·폴더 준비 완료 확인. 배포 경로 `/opt/moahome`과 2GiB 스왑 활성화 직접 확인 |
| 05 | Docker·Compose·Certbot 설치 | 완료 | 운영 Compose·컨테이너 실행과 실제 Certbot 발급·갱신 모의 실행으로 확인 |
| 06 | RDS PostgreSQL 생성 | 완료 | `moahome-db-prod` 생성 사용자 확인. PostgreSQL 17.11 접속 직접 확인. DB 세부 사양·백업 보존 기간은 15번에서 재확인 |
| 07 | Lightsail ↔ RDS 연결 | 완료 | 사설 주소 TCP 5432 연결, `sslmode=verify-full`·TLS 1.3 접속 확인. `moahome` DB와 앱 계정 `moahome_app`의 접속·스키마 USAGE·CREATE 권한 확인 |
| 08 | 운영 환경 파일 작성 | 완료 | 서버의 `.env.prod`·`.deploy.env` 준비와 운영 기동 확인. 웹 Origin·로그인 완료 URL은 파일과 실행 중 컨테이너에서 직접 확인 |
| 09 | GitHub Actions·배포 이미지 준비 | 완료 | main의 Server CI·운영 컨테이너 검증·GHCR 게시 성공 및 해당 이미지의 운영 실행 확인. 버전·실행 근거는 [Server 검증 기록](../../server/docs/deploymentGuide.md#7-현재-검증-범위) 참조 |
| 10 | API DNS 연결 | 완료 | 가비아 `api` A 레코드 → `43.203.59.128`을 공개 DNS 두 곳에서 직접 확인. 확인 당시 API AAAA 레코드 없음 |
| 11 | Nginx·HTTPS 설정 | 완료 | 인증서 발급·HTTP 308 전환·HTTPS 인증서 검증과 갱신 모의 실행·Nginx reload 성공 확인. 전용 갱신 타이머 활성화·기본 타이머 비활성화 직접 확인 |
| 12 | Spring Boot·Redis 배포 | 완료 | API·Redis·Nginx 모두 healthy, Flyway 적용·JPA 초기화·기동 및 외부 readiness `HTTP 200 {"status":"UP"}` 직접 확인 |
| 13 | Vercel 프론트 배포 | 완료 | `main`·Root Directory `client`·Next.js Import 설정과 운영 공개 URL 입력 사용자 확인. `https://villamoa.kr`의 Vercel HTTPS `HTTP 200` 직접 확인 |
| 14 | 실제 서비스 검증 | 완료 — 사용자 확인 | 카카오 로그인·로그아웃, 주민 등록, 관리비·수납 등 계획한 실제 서비스 검증 전체가 정상 동작한다고 사용자가 확인. 개별 시나리오의 실행 로그는 별도로 수집하지 않음 |
| 15 | 백업·복구·운영 점검 | 대기 | 아래 남은 점검 항목을 수행한 뒤 실제 사용 준비 완료 여부 판단 |

15번에서 남은 항목은 [백업·복구와 관측](#7-백업복구와-관측)을 기준으로 확인합니다.

- RDS 자동 백업의 실제 보존 기간·복원 가능 시점과 별도 DB에서의 복원 검증
- 운영 암호화·HMAC 키와 환경 설정의 서버 외부 보관, 복원한 DB와 기존 키를 함께 사용하는 복구 검증
- Lightsail 스냅샷·재시작 후 서비스 복구, Redis 데이터·세션 처리와 이전 이미지·DB 복구 절차 점검
- 로그 회전·디스크·메모리·DB·오류·인증서 만료의 수집·알림과 정기 점검 방법 확인

운영 재배포 경로와 관련해서는 위 Vercel 후속 배포 설정을 확인해야 합니다. Server CI의 Node.js 20 대상 Action 경고에 대응해 `gradle/actions/setup-gradle@v5`와 `docker/login-action@v4`로 워크플로를 갱신했습니다. 두 액션의 공식 메타데이터에서 `runs.using: node24`를 확인했으며, 이 변경을 반영한 GitHub Actions 실행 결과는 아직 확인하지 않았습니다. 앞서 완료한 CI·GHCR 게시 성공과 구분합니다.

### 2026-10-30 배포 준비·로컬 검증 기록

2026-10-30 운영용 Dockerfile·Compose·Nginx·Certbot 스크립트·GitHub Actions·Health 구현과 격리 로컬 검증 스크립트를 작성했습니다. 파일 위치·실행법과 검증 범위는 [Server 배포 가이드](../../server/docs/deploymentGuide.md)를 참조합니다. 아래는 당시 로컬 검증 기록이며, 다음 날의 외부 서비스 구축·검증은 위 기록과 구분합니다.

같은 날 Client의 ESLint·TypeScript 타입 검사와 기본 Turbopack 프로덕션 빌드가 통과했습니다. 최종 로컬 전체 검사는 `client/`에서 `PLAYWRIGHT_CHANNEL=chrome npm test -- --workers=2 --reporter=dot,html`로 실행해 617개 모두 통과했습니다(API 프로젝트 121개·Chromium 프로젝트 496개, 실패·중단·미실행 없음). 이전 API 테스트 129개 기록은 최초 전체 검사의 부분 통과 수를 혼동한 것으로 121개로 정정합니다.

현재 요구사항의 PC 초대 모달·모바일 가입 경로, 주민 표시·권한 복귀·공통 오류·로딩을 기준으로 테스트 기대값을 갱신했습니다. 취소된 요청과 완료 응답을 구분하고, 스크롤·소수점 좌표와 단계 전환 완료를 확인하도록 테스트를 수정했습니다. 초기 설정 이동의 일회성 실패는 같은 코드로 10회 반복 통과한 뒤 최종 전체 검사에서도 통과했습니다. 화면·업무 로직 변경 없이 E2E와 검증 환경을 정리한 결과입니다.

개발 서버에서 manifest 읽기 오류와 Fast Refresh 간섭이 확인돼, 브라우저 통합 검사는 테스트 전용 환경변수로 `.next-test/`에 프로덕션 빌드 후 `next start`를 실행하도록 변경했습니다. 로컬 기본 worker는 1개이며 Client CI와 위 전체 로컬 검사는 2개를 사용합니다. 결과 열기·화면 첨부·실패 Trace 보관은 [Client 검증 안내](../../client/README.md#검증)를 따릅니다. Client CI는 전체 검사 실패 시 배포하지 않으며 생성된 HTML 보고서·테스트 결과를 성공·실패와 관계없이 7일간 보관하도록 설정했습니다. 이 로컬 검사는 모의 API·주소 검색 SDK를 사용하므로 실제 카카오·API 서버·DB·Redis 연동과 운영 배포 완료 여부는 별도 확인합니다.

이후 공유된 GitHub Actions 로그에서는 worker 1개로 약 19.3분 실행해 609개 통과·8개 실패가 확인됐습니다. 주소 검색에서 Escape로 부모 등록창까지 닫히는 실제 오류와 테스트의 알림 선택자·Mac 전용 경로·붙여넣기 단축키를 수정했습니다. CI는 전체 검사를 worker 2개로 실행하고 테스트 서버 시작에 포함된 프로덕션 빌드를 별도로 중복하지 않도록 변경했으며, Client·Server 결과 업로드 액션을 Node.js 24 기반 `actions/upload-artifact@v7`로 갱신했습니다. 수정 후 로컬 `PLAYWRIGHT_CHANNEL=chrome npm test -- --workers=2`는 617개 모두 통과했습니다(약 7.4분). 주소 검색 동작은 개발 서버에서도 1440·390·320px로 통과했습니다. 수정 후 GitHub 재실행 결과와 실제 CI 시간은 아직 확인하지 않았습니다.

## 참고 자료

- [Lightsail VPC 피어링](https://docs.aws.amazon.com/lightsail/latest/userguide/lightsail-how-to-set-up-vpc-peering-with-aws-resources.html)
- [RDS PostgreSQL TLS](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/PostgreSQL.Concepts.General.SSL.html)
- [Nginx Docker 운영](https://docs.nginx.com/nginx/admin-guide/installing-nginx/installing-nginx-docker/)
- [Certbot webroot·자동 갱신·hook](https://eff-certbot.readthedocs.io/en/stable/using.html)
- [Redis 영속화](https://redis.io/docs/latest/operate/oss_and_stack/management/persistence/)
- [Compose 준비 상태와 시작 순서](https://docs.docker.com/compose/how-tos/startup-order/)
- [GitHub 호스팅 러너](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)
- [Vercel GitHub Actions 연동](https://vercel.com/docs/git/vercel-for-github#using-github-actions)
- [Lightsail 메모리·디스크 지표 수집](https://repost.aws/knowledge-center/lightsail-monitor-with-cloudwatch)
