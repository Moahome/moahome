-- 기존 세대·주민 데이터는 유지하며 차량 연결도 당시의 세대 관계로 한정합니다.
ALTER TABLE unit_residents ADD CONSTRAINT unit_residents_vehicle_reference_unique
    UNIQUE (property_id, id, unit_id);

CREATE TABLE resident_vehicles (
    id uuid PRIMARY KEY,
    property_id uuid NOT NULL REFERENCES properties(id),
    unit_id uuid NOT NULL,
    unit_resident_id uuid,
    plate_encrypted text NOT NULL CHECK (btrim(plate_encrypted) <> ''),
    plate_hmac varchar(64) NOT NULL CHECK (plate_hmac ~ '^[0-9a-f]{64}$'),
    model varchar(50),
    color varchar(30),
    memo_encrypted text,
    status varchar(20) NOT NULL CHECK (status IN ('ACTIVE', 'RELEASED')),
    revision bigint NOT NULL CHECK (revision >= 1),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    released_at timestamptz,
    created_by uuid NOT NULL REFERENCES users(id),
    updated_by uuid NOT NULL REFERENCES users(id),
    UNIQUE (property_id, id),
    FOREIGN KEY (property_id, unit_id) REFERENCES units(property_id, id),
    FOREIGN KEY (property_id, unit_resident_id, unit_id) REFERENCES unit_residents(property_id, id, unit_id),
    CHECK ((status = 'ACTIVE' AND released_at IS NULL) OR (status = 'RELEASED' AND released_at IS NOT NULL)),
    CHECK (updated_at >= created_at),
    CHECK (released_at IS NULL OR released_at >= created_at)
);
-- 업무 잠금 외에도 DB가 등록 중 번호의 유일성을 보장합니다. 해제 후 새 등록은 허용합니다.
CREATE UNIQUE INDEX resident_vehicles_active_plate_idx ON resident_vehicles(property_id, plate_hmac)
    WHERE status = 'ACTIVE';
CREATE INDEX resident_vehicles_list_idx ON resident_vehicles(property_id, status, created_at DESC, id DESC);
CREATE INDEX resident_vehicles_unit_idx ON resident_vehicles(property_id, unit_id, status);

-- 변경 원문 대신 요청 지문과 적용 버전만 남깁니다. 차량과 같은 트랜잭션에서 저장합니다.
CREATE TABLE resident_vehicle_commands (
    id uuid PRIMARY KEY,
    property_id uuid NOT NULL REFERENCES properties(id),
    vehicle_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES users(id),
    action varchar(10) NOT NULL CHECK (action IN ('REGISTER', 'UPDATE', 'RELEASE')),
    fingerprint varchar(64) NOT NULL CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
    applied_revision bigint NOT NULL CHECK (applied_revision >= 1),
    created_at timestamptz NOT NULL,
    FOREIGN KEY (property_id, vehicle_id) REFERENCES resident_vehicles(property_id, id),
    UNIQUE (vehicle_id, applied_revision)
);
