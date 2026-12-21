-- =====================================================================================
-- 주차 면제권 표 만들기
-- 프로젝트: Health_mr
-- 설명: 진단서를 발급받은 환자에게 주는 주차 면제권을 한 건씩 적는 표이다
--       실제 주차 요금은 계산하지 않고 외부 주차 시스템과도 연결하지 않는다
--       차량번호는 암호문으로만 저장하고 중복 확인용 값은 기관 코드가 섞인 해시이다
--       유일 키 세 개가 한 진단서에 한 번 그리고 같은 날 같은 환자와 같은 차량에 한 번을 지킨다
--       끝난 면제권은 날짜 키를 비워서 같은 날 다른 진단서로 다시 받을 수 있게 하지만
--       사용 완료 면제권은 날짜 키를 유지해서 같은 날 다시 받지 못하게 한다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS parking_exemption_pass (
    pass_id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '면제권 번호',
    intt_cd                VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    certificate_id         BIGINT       NOT NULL COMMENT '진단서 번호',
    certificate_number     VARCHAR(40)  NOT NULL COMMENT '진단서 발급번호',
    patient_no             BIGINT       NOT NULL COMMENT '환자 번호',
    vehicle_no_enc         VARCHAR(500) NULL COMMENT '차량번호 암호문 파기하면 비어 있음',
    vehicle_no_hmac        CHAR(64)     NULL COMMENT '차량번호 중복 확인용 해시 파기하면 비어 있음',
    vehicle_no_masked      VARCHAR(30)  NOT NULL COMMENT '가린 차량번호',
    exempt_minutes         INT          NOT NULL COMMENT '발급 때 정한 면제 시간 분',
    pass_date              DATE         NOT NULL COMMENT '발급 날짜 기관 시간대 기준',
    valid_until            DATETIME(6)  NOT NULL COMMENT '이 시각 전까지만 사용 가능',
    zone_id                VARCHAR(40)  NOT NULL COMMENT '날짜 기준 시간대',
    policy_version         VARCHAR(40)  NOT NULL COMMENT '발급 때 적용한 정책 버전',
    status                 VARCHAR(20)  NOT NULL COMMENT '상태',
    settlement_status      VARCHAR(20)  NOT NULL COMMENT '외부 정산 상태 연동 전에는 연동 없음',
    version                BIGINT       NOT NULL COMMENT '변경 확인용 버전',
    source_once_key        VARCHAR(80)  NOT NULL COMMENT '한 진단서에 한 번만 발급하기 위한 키',
    active_patient_day_key VARCHAR(100) NULL COMMENT '같은 날 같은 환자 한 번만 발급하기 위한 키',
    active_vehicle_day_key VARCHAR(120) NULL COMMENT '같은 날 같은 차량 한 번만 발급하기 위한 키',
    issued_by              BIGINT       NOT NULL COMMENT '발급한 직원 번호',
    issued_at              DATETIME(6)  NOT NULL COMMENT '발급 시각',
    used_by                BIGINT       NULL COMMENT '사용 처리한 직원 번호',
    used_at                DATETIME(6)  NULL COMMENT '사용 시각',
    cancelled_by           BIGINT       NULL COMMENT '취소한 직원 번호 자동 취소는 비어 있음',
    cancelled_at           DATETIME(6)  NULL COMMENT '취소 시각',
    cancel_reason          VARCHAR(200) NULL COMMENT '취소 사유',
    closed_at              DATETIME(6)  NULL COMMENT '사용 취소 만료로 끝난 시각',
    vehicle_purged_at      DATETIME(6)  NULL COMMENT '차량번호 원문을 파기한 시각',
    PRIMARY KEY (pass_id),
    UNIQUE KEY uk_pass_source_once (source_once_key),
    UNIQUE KEY uk_pass_patient_day (active_patient_day_key),
    UNIQUE KEY uk_pass_vehicle_day (active_vehicle_day_key),
    KEY idx_pass_institution_date (intt_cd, pass_date, pass_id),
    KEY idx_pass_certificate (intt_cd, certificate_id),
    KEY idx_pass_status_closed (status, closed_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '주차 면제권';
