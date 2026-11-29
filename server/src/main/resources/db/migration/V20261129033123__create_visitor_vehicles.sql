-- UUID·번호 검색값과 날짜 구간을 함께 비교하는 배제 제약에 PostgreSQL 기본 제공 확장을 사용합니다.
-- 적용 계정의 DB CREATE 권한과 public의 btree_gist 설치 여부는 배포 전에 별도 점검합니다.
CREATE EXTENSION IF NOT EXISTS btree_gist WITH SCHEMA public;

CREATE TABLE visitor_vehicles (
    id uuid PRIMARY KEY,
    property_id uuid NOT NULL REFERENCES properties(id),
    unit_id uuid NOT NULL,
    plate_encrypted text NOT NULL CHECK (btrim(plate_encrypted) <> ''),
    plate_hmac varchar(64) NOT NULL CHECK (plate_hmac ~ '^[0-9a-f]{64}$'),
    model varchar(50),
    color varchar(30),
    memo_encrypted text,
    start_date date NOT NULL CHECK (start_date >= DATE '0001-01-01' AND start_date < DATE '9999-01-01'),
    allowed_days integer NOT NULL CHECK (allowed_days BETWEEN 1 AND 365),
    revision bigint NOT NULL CHECK (revision >= 1),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    released_at timestamptz,
    created_by uuid NOT NULL REFERENCES users(id),
    updated_by uuid NOT NULL REFERENCES users(id),
    UNIQUE (property_id, id),
    FOREIGN KEY (property_id, unit_id) REFERENCES units(property_id, id),
    CHECK (updated_at >= created_at),
    CHECK (released_at IS NULL OR released_at >= created_at),
    -- 시작일 포함·종료 경계 제외로 인접한 방문은 허용합니다. 주민 차량 원본과는 별도 제한입니다.
    CONSTRAINT visitor_vehicles_period_exclusion EXCLUDE USING gist (
        property_id public.gist_uuid_ops WITH =,
        plate_hmac public.gist_text_ops WITH =,
        daterange(start_date, start_date + allowed_days, '[)') WITH &&
    ) WHERE (released_at IS NULL)
);
CREATE INDEX visitor_vehicles_list_idx ON visitor_vehicles(property_id, created_at DESC, id DESC);
CREATE INDEX visitor_vehicles_unit_idx ON visitor_vehicles(property_id, unit_id, start_date);

CREATE TABLE visitor_vehicle_commands (
    id uuid PRIMARY KEY,
    property_id uuid NOT NULL REFERENCES properties(id),
    vehicle_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES users(id),
    action varchar(10) NOT NULL CHECK (action IN ('REGISTER','UPDATE','EXTEND','RELEASE')),
    fingerprint varchar(64) NOT NULL CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
    applied_revision bigint NOT NULL CHECK (applied_revision >= 1),
    previous_start_date date,
    previous_allowed_days integer CHECK (previous_allowed_days BETWEEN 1 AND 365),
    applied_start_date date NOT NULL,
    applied_allowed_days integer NOT NULL CHECK (applied_allowed_days BETWEEN 1 AND 365),
    created_at timestamptz NOT NULL,
    FOREIGN KEY (property_id, vehicle_id) REFERENCES visitor_vehicles(property_id, id),
    UNIQUE (vehicle_id, applied_revision),
    CHECK ((previous_start_date IS NULL) = (previous_allowed_days IS NULL)),
    CHECK ((action = 'REGISTER') = (previous_start_date IS NULL)),
    CHECK ((action = 'REGISTER') = (applied_revision = 1))
);
