-- =============================================================================
-- base: 기본 구조 맞추기
-- -----
-- 목적
-- - 접수와 조회 기록과 환자 번호와 여권번호와 전자동의서 구조를 맞춘다
-- 대상
-- - MySQL
-- 주의
-- - up1 rename 부터 up6 survey 까지 번호 순서로 실행한다
-- - 오류가 나면 바로 멈추고 원인을 고친 뒤 멈춘 파일부터 다시 실행한다
-- - 새 데이터베이스에는 실행하지 않는다 새 데이터베이스는 ms 묶음을 쓴다
-- - 실행하기 전에 데이터베이스를 백업하고 서버를 멈춘다
-- =============================================================================

-- ---
-- add_audit_log_outcome_column: 조회 기록 표에 결과 칸 추가
-- 예전 DB 의 audit_log 에는 outcome 칸이 없다
-- 조회 사유 칸을 이 칸 뒤에 넣으므로 조회 사유 칸보다 먼저 실행한다
-- 이미 칸이 있으면 넘어간다
-- ---
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'audit_log' AND column_name = 'outcome');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE audit_log ADD COLUMN outcome VARCHAR(20) NULL COMMENT ''처리 결과'' AFTER user_agent', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- add_check_in_day_and_department_columns: 접수 표에 하루 기준 칸과 진료과 칸 추가
-- 지금 코드는 같은 환자가 같은 날 같은 진료과에 두 번 접수되지 않게 하루 기준 칸을 쓴다
-- 예전 DB 에는 이 세 칸이 없다 없으면 더하고 있으면 넘어간다
-- 하루 기준 칸은 비어 있는 줄만 접수 시각의 날짜로 채운다 이미 값이 있으면 건드리지 않는다
-- 기존 줄의 중복 순번과 진료과 칸은 비워 둔다 그래서 기존 줄에는 하루 한 번 접수 규칙이 걸리지 않는다
-- 기존 접수는 모두 지난 날짜라 새 접수와 겹치지 않는다
-- ---
-- 1. checkin_day 칸
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'check_in' AND column_name = 'checkin_day');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE check_in ADD COLUMN checkin_day DATE NULL COMMENT ''접수 날짜''', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. dup_slot 칸
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'check_in' AND column_name = 'dup_slot');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE check_in ADD COLUMN dup_slot INT NULL COMMENT ''같은 날 중복 순번''', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. department_id 칸
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'check_in' AND column_name = 'department_id');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE check_in ADD COLUMN department_id BIGINT NULL COMMENT ''진료과 번호''', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. 하루 기준 칸 채우기
UPDATE check_in SET checkin_day = DATE(check_in_date) WHERE checkin_day IS NULL AND check_in_date IS NOT NULL;

-- ---
-- expand_role_columns: 약사와 의무기록실 역할이 추가되어 role 열을 넓힌다.
-- ddl-auto=update는 기존 열의 길이나 ENUM 값 목록을 바꾸지 않는다. 이미 만들어진 DB에는 직접 실행한다.
-- Hibernate가 role 열을 MySQL ENUM으로 만들었어도 VARCHAR로 바꾸면 새 값을 넣을 수 있다.
-- ---
ALTER TABLE `user` MODIFY COLUMN `role` VARCHAR(20) NOT NULL;
ALTER TABLE `employment_history` MODIFY COLUMN `role` VARCHAR(20) NOT NULL;

-- ---
-- add_audit_log_reason_column: 환자 조회 기록에 조회 사유 칸 추가
-- 누가 환자 정보를 열어 봤는지 남기는 기록표에 사유를 적는 칸을 더한다
-- ---
-- 1. 조회 사유 칸 추가
-- 설명: 사유 입력은 선택이라 비워 둘 수 있다
--       글자 수는 200자까지이며 넘으면 화면에서 오류가 난다
--       이미 칸이 있으면 아무것도 하지 않고 넘어간다

SET @col_exists = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'audit_log'
      AND column_name = 'reason'
);

SET @ddl = IF(
    @col_exists = 0,
    'ALTER TABLE audit_log ADD COLUMN reason VARCHAR(200) NULL COMMENT ''조회 사유 선택 입력'' AFTER outcome',
    'SELECT ''조회 사유 칸이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. 결과 확인
-- 설명: 칸이 만들어졌는지 한 줄로 보여 준다

SELECT column_name, data_type, character_maximum_length, is_nullable, column_comment
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'audit_log'
  AND column_name = 'reason';

-- ---
-- create_document_tables: 의료 문서 정보 표 만들기
-- 스캔 문서와 동의서 같은 파일의 정보를 남기는 표 두 개를 만든다
-- 파일 자체는 저장소에 있고 이 표에는 위치와 SHA-256 값과 버전만 둔다
-- 환자는 번호로만 연결하고 이름과 주민번호와 연락처는 넣지 않는다
-- ---
-- 1. 문서 표
-- 설명: 문서 하나에 한 줄이다. 최신 버전 번호를 함께 둔다
--       이미 표가 있으면 아무것도 하지 않는다

CREATE TABLE IF NOT EXISTS medical_documents (
    document_id     BIGINT      NOT NULL AUTO_INCREMENT COMMENT '문서 번호',
    patient_no      BIGINT      NOT NULL COMMENT '환자 번호',
    encounter_id    BIGINT      NULL     COMMENT '진료 번호 선택',
    document_type   VARCHAR(50) NOT NULL COMMENT '문서 종류',
    current_version INT         NOT NULL COMMENT '최신 버전 번호',
    status          VARCHAR(20) NOT NULL COMMENT '상태',
    created_by      BIGINT      NOT NULL COMMENT '올린 사람',
    created_at      DATETIME(6) NOT NULL COMMENT '올린 시각',
    PRIMARY KEY (document_id),
    KEY idx_medical_documents_patient (patient_no)
) COMMENT = '의료 문서';

-- 2. 문서 버전 표
-- 설명: 파일을 올릴 때마다 한 줄이 늘어난다. 지난 버전은 지우거나 고치지 않는다
--       같은 문서에서 버전 번호가 겹치면 저장되지 않는다

CREATE TABLE IF NOT EXISTS document_versions (
    version_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '버전 기록 번호',
    document_id  BIGINT       NOT NULL COMMENT '문서 번호',
    version_no   INT          NOT NULL COMMENT '버전 번호',
    sha256       CHAR(64)     NOT NULL COMMENT '파일의 SHA-256 값',
    object_key   VARCHAR(300) NOT NULL COMMENT '저장소 안의 파일 위치',
    content_type VARCHAR(100) NOT NULL COMMENT '파일 종류',
    size_bytes   BIGINT       NOT NULL COMMENT '파일 크기',
    uploaded_by  BIGINT       NOT NULL COMMENT '올린 사람',
    uploaded_at  DATETIME(6)  NOT NULL COMMENT '올린 시각',
    PRIMARY KEY (version_id),
    UNIQUE KEY uk_document_version (document_id, version_no),
    UNIQUE KEY uk_document_object_key (object_key),
    CONSTRAINT fk_document_versions_document FOREIGN KEY (document_id) REFERENCES medical_documents (document_id)
) COMMENT = '의료 문서 버전';

-- 3. 결과 확인

SELECT table_name, table_comment
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN ('medical_documents', 'document_versions');

-- ---
-- create_dur_contraindication_table: 병용금기 표 만들기
-- 같이 처방하면 안 되는 약 두 개의 쌍을 한 줄씩 담는 표를 만든다
-- 한국의약품안전관리원이 공개한 병용금기 파일을 가져와서 채운다
-- 이 표에는 약품 정보만 있고 환자 정보는 없다
-- ---
-- 1. 병용금기 표
-- 설명: 약 A와 약 B가 한 쌍이다. 제품코드는 9자리로 맞춰서 넣는다
--       원본이 8자리면 앞에 0을 붙여 저장하고 원래 값은 따로 남긴다
--       같은 쌍이 A와 B 순서를 바꿔서 한 번 더 들어올 수 있어서 쌍에는 유일 조건을 걸지 않는다
--       이미 표가 있으면 아무것도 하지 않는다

CREATE TABLE IF NOT EXISTS dur_contraindication (
    dur_id             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '병용금기 번호',
    product_code_a     VARCHAR(9)    NOT NULL COMMENT '약 A 제품코드 9자리로 맞춘 값',
    product_code_b     VARCHAR(9)    NOT NULL COMMENT '약 B 제품코드 9자리로 맞춘 값',
    product_code_a_raw VARCHAR(20)   NOT NULL COMMENT '약 A 제품코드 원본 값',
    product_code_b_raw VARCHAR(20)   NOT NULL COMMENT '약 B 제품코드 원본 값',
    product_name_a     VARCHAR(200)  NULL     COMMENT '약 A 제품명',
    product_name_b     VARCHAR(200)  NULL     COMMENT '약 B 제품명',
    notice_no          VARCHAR(20)   NULL     COMMENT '고시 번호',
    applied_date       DATE          NULL     COMMENT '고시 적용일',
    reason             VARCHAR(500)  NULL     COMMENT '금기 사유',
    PRIMARY KEY (dur_id),
    KEY idx_dur_contraindication_a_b (product_code_a, product_code_b),
    KEY idx_dur_contraindication_b (product_code_b)
) COMMENT = '병용금기 약품 쌍';

-- ---
-- create_drug_code_mapping_table: 약품 코드 연결 표 만들기
-- 처방에 쓰는 품목기준코드와 병용금기 파일의 제품코드를 이어 주는 표를 만든다
-- 건강보험심사평가원의 약가마스터 의약품표준코드 파일을 가져와서 채운다
-- 이 표에는 약품 정보만 있고 환자 정보는 없다
-- ---
-- 1. 약품 코드 연결 표
-- 설명: 품목기준코드 하나에 제품코드가 여러 개 이어질 수 있다
--       같은 두 코드의 쌍은 한 번만 저장한다
--       취소된 약품도 지난 처방을 찾을 수 있게 남기고 취소 여부만 표시한다
--       이미 표가 있으면 아무것도 하지 않는다

CREATE TABLE IF NOT EXISTS drug_code_mapping (
    mapping_id   BIGINT     NOT NULL AUTO_INCREMENT COMMENT '연결 번호',
    item_seq     VARCHAR(9) NOT NULL COMMENT '품목기준코드',
    product_code VARCHAR(9) NOT NULL COMMENT '제품코드',
    cancelled    TINYINT(1) NOT NULL DEFAULT 0 COMMENT '취소된 약품 여부',
    PRIMARY KEY (mapping_id),
    UNIQUE KEY uk_drug_code_mapping_pair (item_seq, product_code),
    KEY idx_drug_code_mapping_product (product_code)
) COMMENT = '품목기준코드와 제품코드 연결';

-- ---
-- create_ai_control_table: AI 사용 스위치 표 만들기
-- 관리자가 AI 호출을 켜고 끄는 값을 담는다
-- 서버가 여러 대여도 모두 이 표를 읽어서 같은 값을 따른다
-- 줄이 없으면 꺼진 것으로 본다
-- ---
-- 1. AI 사용 스위치 표
-- 설명: 범위는 전체와 작업 종류와 제공사 세 가지이다
--       전체 줄과 작업 줄이 켜져 있어야 호출한다
--       제공사 줄은 끄는 용도로만 쓴다
--       이미 표가 있으면 아무것도 하지 않는다

CREATE TABLE IF NOT EXISTS ai_control (
    scope_key   VARCHAR(64)   NOT NULL COMMENT '범위 이름 예 GLOBAL 또는 TASK 뒤에 작업 이름',
    enabled     BOOLEAN       NOT NULL DEFAULT FALSE COMMENT '켜짐 여부',
    reason      VARCHAR(200)  NULL     COMMENT '바꾼 사유',
    updated_by  BIGINT        NULL     COMMENT '바꾼 관리자 번호',
    updated_at  DATETIME(6)   NOT NULL COMMENT '바꾼 시각',
    PRIMARY KEY (scope_key)
) COMMENT = 'AI 사용 스위치';

-- ---
-- create_ai_budget_usage_table: AI 비용 사용량 표 만들기
-- 날짜별과 달별로 AI 비용을 원 단위로 모은다
-- 호출 전에 예상 비용을 먼저 잡아 두고 호출 뒤 실제 비용으로 바꾼다
-- 한도는 설정값이고 이 표에는 쓴 금액과 잡아 둔 금액만 있다
-- ---
-- 1. AI 비용 사용량 표
-- 설명: 기간 키는 날짜면 2026-12-16 모양이고 달이면 2026-12 모양이다
--       쓴 금액과 잡아 둔 금액을 더한 값이 한도를 넘지 않을 때만 새 호출을 받는다
--       이미 표가 있으면 아무것도 하지 않는다

CREATE TABLE IF NOT EXISTS ai_budget_usage (
    period_key    VARCHAR(10)    NOT NULL COMMENT '기간 키',
    period_type   VARCHAR(10)    NOT NULL COMMENT '기간 종류 DAY 또는 MONTH',
    used_won      DECIMAL(14,4)  NOT NULL DEFAULT 0 COMMENT '정산을 마친 금액',
    reserved_won  DECIMAL(14,4)  NOT NULL DEFAULT 0 COMMENT '호출 전에 잡아 둔 금액',
    updated_at    DATETIME(6)    NOT NULL COMMENT '마지막으로 바뀐 시각',
    PRIMARY KEY (period_key)
) COMMENT = 'AI 비용 사용량';

-- ---
-- create_ai_call_record_table: AI 호출 기록 표 만들기
-- AI 호출 한 번마다 한 줄을 남긴다
-- 막힌 호출도 사유와 함께 남긴다
-- 보낸 문장과 받은 문장은 남기지 않는다
-- ---
-- 1. AI 호출 기록 표
-- 설명: 비용을 잡아 둔 호출은 RESERVED로 시작해서 정산되면 SETTLED가 된다
--       호출하지 못하고 돌려준 비용은 RELEASED가 된다
--       서버가 멈춰서 오래 RESERVED로 남은 줄은 예상 비용으로 정산한다
--       막힌 호출은 BLOCKED이고 비용이 없다
--       이미 표가 있으면 아무것도 하지 않는다

CREATE TABLE IF NOT EXISTS ai_call_record (
    call_id          BIGINT         NOT NULL AUTO_INCREMENT COMMENT '호출 기록 번호',
    request_id       VARCHAR(36)    NOT NULL COMMENT '같은 요청을 묶는 번호',
    task_name        VARCHAR(40)    NOT NULL COMMENT '작업 종류',
    source_name      VARCHAR(40)    NULL     COMMENT '입력을 만든 곳',
    provider         VARCHAR(20)    NULL     COMMENT '제공사',
    status           VARCHAR(10)    NOT NULL COMMENT '상태',
    outcome          VARCHAR(40)    NULL     COMMENT '결과 또는 막힌 사유',
    day_key          VARCHAR(10)    NULL     COMMENT '비용을 잡은 날짜 키',
    month_key        VARCHAR(10)    NULL     COMMENT '비용을 잡은 달 키',
    estimated_won    DECIMAL(14,4)  NOT NULL DEFAULT 0 COMMENT '예상 비용',
    actual_won       DECIMAL(14,4)  NULL     COMMENT '실제 비용',
    input_tokens     INT            NULL     COMMENT '입력 토큰 수',
    output_tokens    INT            NULL     COMMENT '출력 토큰 수',
    latency_millis   BIGINT         NULL     COMMENT '걸린 시간',
    created_at       DATETIME(6)    NOT NULL COMMENT '만든 시각',
    settled_at       DATETIME(6)    NULL     COMMENT '정산한 시각',
    PRIMARY KEY (call_id),
    KEY idx_ai_call_record_status_created (status, created_at),
    KEY idx_ai_call_record_created (created_at)
) COMMENT = 'AI 호출 기록';

-- ---
-- create_ai_job_run_table: AI 작업 실행 기록 표 만들기
-- 야간 작업 같은 정기 작업이 한 구간에 한 번만 돌도록 막고 실행 결과를 남긴다
-- 서버가 여러 대여도 작업 이름과 구간이 같은 줄은 하나만 생긴다
-- ---
-- 1. AI 작업 실행 기록 표
-- 설명: 먼저 줄을 만든 서버만 작업을 맡는다
--       맡은 서버는 만료 시각 전에 끝내야 한다
--       서버가 멈춰 만료 시각이 지나면 다른 서버가 다시 맡는다
--       실패한 작업도 정한 횟수까지 다시 맡을 수 있다
--       이미 표가 있으면 아무것도 하지 않는다

CREATE TABLE IF NOT EXISTS ai_job_run (
    run_id        BIGINT        NOT NULL AUTO_INCREMENT COMMENT '실행 기록 번호',
    job_name      VARCHAR(60)   NOT NULL COMMENT '작업 이름',
    window_key    VARCHAR(20)   NOT NULL COMMENT '실행 구간 예 날짜',
    status        VARCHAR(12)   NOT NULL COMMENT 'RUNNING SUCCEEDED FAILED 중 하나',
    owner_token   VARCHAR(36)   NOT NULL COMMENT '작업을 맡은 실행 표시',
    attempt       INT           NOT NULL DEFAULT 1 COMMENT '맡은 횟수',
    lease_until   DATETIME(6)   NOT NULL COMMENT '맡은 상태가 끝나는 시각',
    started_at    DATETIME(6)   NOT NULL COMMENT '시작 시각',
    finished_at   DATETIME(6)   NULL     COMMENT '끝난 시각',
    result_count  INT           NULL     COMMENT '처리 건수',
    error_code    VARCHAR(60)   NULL     COMMENT '실패 분류',
    PRIMARY KEY (run_id),
    UNIQUE KEY uk_ai_job_run_job_window (job_name, window_key)
) COMMENT = 'AI 작업 실행 기록';

-- ---
-- create_ai_review_item_table: 데이터 점검 결과 표 만들기
-- 야간 데이터 점검에서 찾은 항목을 관리자가 확인하도록 쌓는다
-- 승인이나 반려는 기록만 남기고 원래 진료 수납 접수 자료는 바꾸지 않는다
-- 환자 이름 같은 개인정보는 넣지 않고 대상 번호만 넣는다
-- ---
-- 1. 데이터 점검 결과 표
-- 설명: 같은 규칙과 같은 대상은 한 줄만 생긴다
--       작업이 다시 돌아도 줄이 늘지 않는다
--       이미 표가 있으면 아무것도 하지 않는다

CREATE TABLE IF NOT EXISTS ai_review_item (
    item_id        BIGINT        NOT NULL AUTO_INCREMENT COMMENT '점검 결과 번호',
    rule_code      VARCHAR(60)   NOT NULL COMMENT '점검 규칙 이름',
    target_type    VARCHAR(30)   NOT NULL COMMENT '대상 종류',
    target_id      BIGINT        NOT NULL COMMENT '대상 번호',
    detail         VARCHAR(200)  NULL     COMMENT '찾은 내용 설명',
    status         VARCHAR(10)   NOT NULL COMMENT 'PENDING APPROVED REJECTED 중 하나',
    detected_window VARCHAR(20)  NOT NULL COMMENT '처음 찾은 작업 구간',
    decided_by     BIGINT        NULL     COMMENT '판단한 관리자 번호',
    decided_at     DATETIME(6)   NULL     COMMENT '판단한 시각',
    decision_note  VARCHAR(200)  NULL     COMMENT '판단 메모',
    created_at     DATETIME(6)   NOT NULL COMMENT '만든 시각',
    PRIMARY KEY (item_id),
    UNIQUE KEY uk_ai_review_item_rule_target (rule_code, target_type, target_id),
    KEY idx_ai_review_item_status (status, created_at)
) COMMENT = '데이터 점검 결과';

-- ---
-- add_payment_lookup_indexes: 수납 조회용 색인 추가
-- 날짜나 상태로 수납을 찾는 조회가 표 전체를 읽지 않게 한다
-- ---
-- 1. 색인 idx_payment_payment_date 추가
-- 설명: 날짜 범위로 수납을 찾을 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'payment'
      AND index_name = 'idx_payment_payment_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_payment_payment_date ON payment (payment_date)',
    'SELECT ''색인 idx_payment_payment_date 이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. 색인 idx_payment_status_date 추가
-- 설명: 상태와 날짜로 미납 수납을 찾을 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'payment'
      AND index_name = 'idx_payment_status_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_payment_status_date ON payment (payment_status, payment_date)',
    'SELECT ''색인 idx_payment_status_date 이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 결과 확인
-- 설명: 만들어진 색인을 보여 준다

SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS columns_in_index
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'payment'
  AND index_name IN ('idx_payment_payment_date','idx_payment_status_date')
GROUP BY index_name;

-- ---
-- add_prescription_date_index: 처방 날짜 색인 추가
-- 날짜로 처방을 찾는 조회가 표 전체를 읽지 않게 한다
-- ---
-- 1. 색인 idx_prescription_prescription_date 추가
-- 설명: 처방 날짜 범위로 찾을 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'prescription'
      AND index_name = 'idx_prescription_prescription_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_prescription_prescription_date ON prescription (prescription_date)',
    'SELECT ''색인 idx_prescription_prescription_date 이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 결과 확인
-- 설명: 만들어진 색인을 보여 준다

SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS columns_in_index
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'prescription'
  AND index_name IN ('idx_prescription_prescription_date')
GROUP BY index_name;

-- ---
-- add_audit_log_entity_index: 조회 기록 대상별 색인 추가
-- 어떤 환자 정보를 누가 열었는지 대상별로 찾는 조회를 빠르게 한다
-- ---
-- 1. 색인 idx_audit_log_entity_created 추가
-- 설명: 대상 종류와 번호로 찾고 최근 순으로 정렬할 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'audit_log'
      AND index_name = 'idx_audit_log_entity_created'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_audit_log_entity_created ON audit_log (entity_type, entity_id, created_at)',
    'SELECT ''색인 idx_audit_log_entity_created 이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 결과 확인
-- 설명: 만들어진 색인을 보여 준다

SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS columns_in_index
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'audit_log'
  AND index_name IN ('idx_audit_log_entity_created')
GROUP BY index_name;

-- ---
-- add_check_in_status_date_index: 접수 상태와 날짜 색인 추가
-- 오래 대기 중인 접수를 찾는 점검이 표 전체를 읽지 않게 한다
-- ---
-- 1. 색인 idx_check_in_status_date 추가
-- 설명: 상태와 접수 시각으로 찾을 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'check_in'
      AND index_name = 'idx_check_in_status_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_check_in_status_date ON check_in (check_in_status, check_in_date)',
    'SELECT ''색인 idx_check_in_status_date 이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 결과 확인
-- 설명: 만들어진 색인을 보여 준다

SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS columns_in_index
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'check_in'
  AND index_name IN ('idx_check_in_status_date')
GROUP BY index_name;

-- ---
-- add_treatment_status_date_index: 진료 상태와 날짜 색인 추가
-- 오래 진행 중인 진료를 찾는 점검이 표 전체를 읽지 않게 한다
-- ---
-- 1. 색인 idx_treatments_status_date 추가
-- 설명: 상태와 진료 시각으로 찾을 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'treatments'
      AND index_name = 'idx_treatments_status_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_treatments_status_date ON treatments (treatment_status, treatment_date)',
    'SELECT ''색인 idx_treatments_status_date 이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 결과 확인
-- 설명: 만들어진 색인을 보여 준다

SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS columns_in_index
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'treatments'
  AND index_name IN ('idx_treatments_status_date')
GROUP BY index_name;

-- ---
-- create_consent_template_table: 전자동의서 양식 표 만들기
-- 동의서 양식과 개정 버전을 보관한다 한 번 배포한 양식은 고치지 않고 새 버전을 만든다
-- ---
-- 1. 양식 표 만들기
-- 설명: 같은 양식 코드에 버전 번호가 하나씩 늘어난다
--       상태는 초안과 배포와 폐기 세 가지이다
--       이미 있으면 아무것도 하지 않고 넘어간다

CREATE TABLE IF NOT EXISTS consent_templates (
    template_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '양식 번호',
    template_code VARCHAR(40)  NOT NULL COMMENT '양식 코드 예 수술 마취 수혈',
    version_no    INT          NOT NULL COMMENT '양식 버전 번호',
    title         VARCHAR(200) NOT NULL COMMENT '양식 제목',
    body_text     TEXT         NOT NULL COMMENT '환자에게 보이는 안내문',
    sections_json TEXT         NOT NULL COMMENT '의사가 채우는 설명 항목 목록',
    checks_json   TEXT         NOT NULL COMMENT '환자가 확인하는 항목 목록',
    status        VARCHAR(20)  NOT NULL COMMENT '초안 배포 폐기',
    created_by    BIGINT       NOT NULL COMMENT '만든 사람 번호',
    created_at    DATETIME(6)  NOT NULL COMMENT '만든 시각',
    published_at  DATETIME(6)  NULL COMMENT '배포한 시각',
    retired_at    DATETIME(6)  NULL COMMENT '폐기한 시각',
    PRIMARY KEY (template_id),
    UNIQUE KEY uk_consent_template_code_version (template_code, version_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '전자동의서 양식';

-- ---
-- create_consent_instance_table: 전자동의서 발행 표 만들기
-- 환자별로 발행한 동의서와 설명 내용과 확정 결과를 보관한다 확정한 동의서는 고치지 않는다
-- ---
-- 1. 발행 표 만들기
-- 설명: 발행할 때 쓴 양식 번호와 버전을 함께 남겨 나중에 양식이 바뀌어도 당시 내용을 알 수 있다
--       정정은 새 줄을 만들고 원래 동의서 번호를 가리킨다
--       이미 있으면 아무것도 하지 않고 넘어간다

CREATE TABLE IF NOT EXISTS consent_instances (
    consent_id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '동의서 번호',
    template_id        BIGINT       NOT NULL COMMENT '발행에 쓴 양식 번호',
    template_code      VARCHAR(40)  NOT NULL COMMENT '발행에 쓴 양식 코드',
    template_version   INT          NOT NULL COMMENT '발행에 쓴 양식 버전',
    patient_no         BIGINT       NOT NULL COMMENT '환자 번호',
    treatment_id       BIGINT       NULL COMMENT '진료 번호',
    status             VARCHAR(20)  NOT NULL COMMENT '발행 서명 확정 대체',
    explanation_json   TEXT         NULL COMMENT '의사가 적은 설명 내용',
    explained_by       BIGINT       NULL COMMENT '설명한 의사 번호',
    explained_at       DATETIME(6)  NULL COMMENT '설명한 시각',
    checks_json        TEXT         NULL COMMENT '환자가 확인한 항목 답',
    signer_type        VARCHAR(20)  NULL COMMENT '본인 또는 대리인',
    signer_name        VARCHAR(100) NULL COMMENT '서명한 사람 이름',
    signer_relation    VARCHAR(50)  NULL COMMENT '환자와의 관계',
    signed_by          BIGINT       NULL COMMENT '서명을 받은 직원 번호',
    signed_at          DATETIME(6)  NULL COMMENT '서명한 시각',
    confirmed_by       BIGINT       NULL COMMENT '확정한 의사 번호',
    confirmed_at       DATETIME(6)  NULL COMMENT '확정한 시각',
    document_id        BIGINT       NULL COMMENT '확정 문서 번호',
    pdf_sha256         VARCHAR(64)  NULL COMMENT '확정 문서 해시',
    corrects_consent_id BIGINT      NULL COMMENT '정정 대상 동의서 번호',
    correction_reason  VARCHAR(200) NULL COMMENT '정정 사유',
    issued_by          BIGINT       NOT NULL COMMENT '발행한 사람 번호',
    issued_at          DATETIME(6)  NOT NULL COMMENT '발행한 시각',
    PRIMARY KEY (consent_id),
    KEY idx_consent_instances_patient (patient_no, issued_at),
    KEY idx_consent_instances_corrects (corrects_consent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '전자동의서 발행';

-- ---
-- create_consent_signature_table: 전자동의서 서명 이미지 표 만들기
-- 환자 서명 이미지와 해시를 동의서와 따로 보관한다 동의서 한 건에 서명은 한 번만 들어간다
-- ---
-- 1. 서명 표 만들기
-- 설명: 동의서 번호가 유일해서 같은 동의서에 서명을 두 번 넣을 수 없다
--       이미 있으면 아무것도 하지 않고 넘어간다

CREATE TABLE IF NOT EXISTS consent_signatures (
    signature_id BIGINT      NOT NULL AUTO_INCREMENT COMMENT '서명 번호',
    consent_id   BIGINT      NOT NULL COMMENT '동의서 번호',
    image_png    MEDIUMBLOB  NOT NULL COMMENT '서명 이미지',
    image_sha256 VARCHAR(64) NOT NULL COMMENT '서명 이미지 해시',
    created_at   DATETIME(6) NOT NULL COMMENT '저장한 시각',
    PRIMARY KEY (signature_id),
    UNIQUE KEY uk_consent_signatures_consent (consent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '전자동의서 서명';

-- ---
-- add_consent_document_version_column: 전자동의서 확정 문서 버전 칸 추가
-- 동의서가 가리키는 문서의 버전 번호를 함께 저장한다 정정이 겹쳐도 올바른 문서를 읽기 위해서이다
-- ---
-- 1. 문서 버전 칸 추가
-- 설명: 이미 칸이 있으면 아무것도 하지 않고 넘어간다

SET @column_exists = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'consent_instances' AND column_name = 'document_version'
);
SET @ddl = IF(@column_exists = 0,
    'ALTER TABLE consent_instances ADD COLUMN document_version INT NULL COMMENT ''확정 문서 버전 번호''',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- create_hl7_inbound_message_table: HL7 수신 메시지 기록 표 만들기
-- 받아서 처리한 HL7 메시지의 제어 번호와 내용 해시와 응답을 보관한다 같은 메시지가 다시 오면 처음 응답을 그대로 돌려주기 위해서이다
-- 환자 이름 같은 메시지 내용은 저장하지 않는다
-- ---
-- 1. 수신 기록 표 만들기
-- 설명: 보낸 시스템과 보낸 기관과 제어 번호의 조합이 유일해서 같은 보낸 쪽의 같은 번호는 두 번 넣을 수 없다
--       제어 번호는 보내는 쪽이 매기는 순번이라 다른 기관끼리는 같은 번호를 쓸 수 있다
--       이미 있으면 아무것도 하지 않고 넘어간다

CREATE TABLE IF NOT EXISTS hl7_inbound_messages (
    message_id       BIGINT       NOT NULL AUTO_INCREMENT COMMENT '수신 기록 번호',
    control_id       VARCHAR(20)  CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '메시지 제어 번호',
    payload_sha256   VARCHAR(64)  NOT NULL COMMENT '메시지 내용 해시',
    message_type     VARCHAR(10)  NOT NULL COMMENT '메시지 종류 예 ADT A04',
    sending_app      VARCHAR(50)  NOT NULL DEFAULT '' COMMENT '보낸 시스템',
    sending_facility VARCHAR(50)  NOT NULL DEFAULT '' COMMENT '보낸 기관',
    ack_code         VARCHAR(2)   NOT NULL COMMENT '응답 코드',
    ack_message      VARCHAR(500) NOT NULL COMMENT '돌려준 응답 전문',
    received_by      BIGINT       NOT NULL COMMENT '받은 사용자 번호',
    received_at      DATETIME(6)  NOT NULL COMMENT '받은 시각',
    PRIMARY KEY (message_id),
    UNIQUE KEY uk_hl7_inbound_sender_control (sending_app, sending_facility, control_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'HL7 수신 메시지 기록';

-- ---
-- update_consent_status_column_comment: 동의서 상태 열 설명 고치기
-- 정정본 취소가 생기면서 상태 값에 취소가 늘었다 열 설명에 취소를 덧붙인다
-- 열의 종류와 길이와 필수 여부는 그대로이고 설명만 바뀐다 여러 번 실행해도 결과가 같다
-- 표를 다시 만들어야 하는 경우에는 조용히 진행하지 않고 실행을 거부하도록 방식을 지정했다
-- 손으로 실행하는 파일이라 이용자가 적은 시간에 실행한다
-- ---
-- 1. 상태 열 설명 바꾸기

ALTER TABLE consent_instances
    MODIFY COLUMN status VARCHAR(20) NOT NULL COMMENT '발행 서명 확정 대체 취소',
    ALGORITHM = INPLACE,
    LOCK = NONE;

-- ---
-- create_patient_number_counter_table: 환자 번호 카운터 표 만들기
-- 환자 번호를 가장 큰 번호에 하나 더하는 방식 대신 이 표의 값을 올려 발급한다
-- 번호를 받을 때 이 줄을 잠그므로 동시에 등록해도 같은 번호가 나가지 않는다
-- 환자를 지워도 값이 줄지 않으므로 지운 번호를 다시 쓰지 않는다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
-- 1. 카운터 표 만들기
-- 설명: 값은 0부터 99999999 까지만 허용한다 환자 번호가 여덟 자리이기 때문이다

CREATE TABLE IF NOT EXISTS patient_number_counter (
    counter_name  VARCHAR(40) NOT NULL COMMENT '카운터 이름',
    current_value BIGINT      NOT NULL COMMENT '마지막으로 발급한 환자 번호',
    updated_at    DATETIME(6) NOT NULL COMMENT '마지막으로 값을 바꾼 시각',
    PRIMARY KEY (counter_name),
    CONSTRAINT chk_patient_number_counter_range CHECK (current_value BETWEEN 0 AND 99999999)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '환자 번호 발급 카운터';

-- ---
-- insert_patient_number_counter_start_value: 환자 번호 카운터 시작값 넣기
-- 지금까지 쓴 환자 번호 가운데 가장 큰 값을 찾아 카운터의 시작값으로 넣는다
-- 환자 표만 보지 않고 동의서 문서 감사 기록에 남은 번호도 본다 지운 환자의 번호가 남아 있을 수 있기 때문이다
-- 이미 값이 있으면 더 큰 경우에만 올리고 절대 내리지 않는다 여러 번 실행해도 안전하다
-- 반드시 앱을 내려 등록을 멈춘 상태에서 실행한다
-- ---
-- 1. 시작값 넣기
-- 설명: 감사 기록은 환자 종류이고 번호가 숫자인 줄만 본다
--       임의의 여유 값을 더하지 않는다 확인할 수 있는 번호만 근거로 삼는다
--       최댓값이 한도를 넘으면 한도로 맞춘다 그러면 등록이 멈춰 사람이 확인하게 된다
--       아래에서 바꾼 시각을 값보다 먼저 적어야 한다 MySQL 은 왼쪽부터 바꾸므로 순서가 바뀌면 시각 비교가 새 값과 하게 된다

INSERT INTO patient_number_counter (counter_name, current_value, updated_at)
SELECT src.counter_name, src.start_value, src.created_at
FROM (
    SELECT 'patient' AS counter_name,
           LEAST(99999999, GREATEST(
               COALESCE((SELECT MAX(patient_no) FROM patient), 0),
               COALESCE((SELECT MAX(patient_no) FROM consent_instances), 0),
               COALESCE((SELECT MAX(patient_no) FROM medical_documents), 0),
               COALESCE((SELECT MAX(CAST(entity_id AS UNSIGNED)) FROM audit_log
                         WHERE entity_type = 'Patient' AND entity_id REGEXP '^[0-9]{1,8}$'), 0)
           )) AS start_value,
           NOW(6) AS created_at
) AS src
ON DUPLICATE KEY UPDATE
    updated_at = IF(src.start_value > patient_number_counter.current_value, src.created_at, patient_number_counter.updated_at),
    current_value = GREATEST(patient_number_counter.current_value, src.start_value);

-- ---
-- add_patient_rrn_hmac_unique_index: 환자 주민번호 인덱스 값에 중복 금지 걸기
-- 같은 주민번호의 환자가 두 번 저장되지 않도록 DB가 마지막에 막는다
-- 인덱스를 새로 만들 때 주민번호는 있는데 인덱스 값이 비어 있는 줄이 있으면 먼저 멈춘다
-- 이 줄은 중복 금지로 막지 못하기 때문이다 이 경우 블라인드 인덱스 백필을 먼저 끝내고 다시 실행한다
-- 같은 값이 두 줄 이상 있으면 인덱스 추가가 실패해서 이 파일도 실패한다
-- 같은 이름의 인덱스가 이미 있고 모양이 맞으면 아무것도 하지 않고 넘어간다
-- 같은 이름인데 모양이 다르면 넘어가지 않고 실패한다
-- ---
-- 1. 같은 이름의 인덱스 모양 확인
-- 설명: 맞는 모양은 중복 금지이고 rrn_hmac 한 열만 첫 번째 자리에 앞부분 자르기 없이 들어 있는 것이다

SET @index_columns = (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND index_name = 'uk_patient_rrn_hmac'
);
SET @index_matches = (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND index_name = 'uk_patient_rrn_hmac'
      AND non_unique = 0 AND column_name = 'rrn_hmac' AND seq_in_index = 1 AND sub_part IS NULL
);

-- 2. 인덱스 값이 비어 있는 줄 확인
-- 설명: 인덱스를 새로 만들 때만 확인한다 이미 맞는 모양이면 다시 실행해도 멈추지 않는다
--       주민번호가 있는데 인덱스 값이 없는 줄이 하나라도 있으면 없는 표를 읽게 해서 멈춘다
--       오류 메시지에 나오는 표 이름이 백필이 먼저 필요하다는 뜻이다

SET @rows_without_hash = (
    SELECT COUNT(*) FROM patient
    WHERE rrn_hmac IS NULL AND patient_rrn IS NOT NULL AND patient_rrn <> ''
);
SET @hash_check = IF((@index_columns = 1 AND @index_matches = 1) OR @rows_without_hash = 0,
    'SELECT 1',
    'SELECT 1 FROM rrn_hmac_backfill_required_before_unique_index');
PREPARE stmt FROM @hash_check;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. 중복 금지 인덱스 만들기
-- 설명: 없으면 만든다 맞는 모양이면 넘어간다
--       모양이 다르면 같은 이름으로 다시 만들려고 해서 이름 중복 오류로 멈춘다
--       표를 다시 만들어야 하는 경우에는 조용히 진행하지 않고 실행을 거부하도록 방식을 지정했다

SET @ddl = IF(@index_columns = 1 AND @index_matches = 1,
    'SELECT 1',
    'ALTER TABLE patient ADD UNIQUE INDEX uk_patient_rrn_hmac (rrn_hmac), ALGORITHM = INPLACE, LOCK = NONE');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- modify_patient_passport_column_length: 환자 여권번호 열 길이 늘리기
-- 여권번호를 암호문으로 저장하려면 열이 더 길어야 한다
-- 입력은 지금처럼 50자까지만 받고 암호문은 최대 240자라서 500자로 넓힌다
-- 길이를 바꾸면 표를 복사하므로 실행하는 동안 이 표에 쓰기가 막힌다
-- 실행 전에 앱을 모두 내려야 하고 실행 시간은 실제 행 수로 미리 재야 한다
-- 이미 500자 이상이면 아무것도 하지 않는다
-- 열이 없으면 없는 표를 읽게 해서 멈춘다
-- ---
SET @passport_length = (
    SELECT character_maximum_length FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'patient_passport'
);
SET @ddl = IF(@passport_length IS NULL,
    'SELECT 1 FROM patient_passport_column_missing',
    IF(@passport_length >= 500,
        'SELECT 1',
        'ALTER TABLE patient MODIFY COLUMN patient_passport VARCHAR(500) NULL, ALGORITHM = COPY, LOCK = SHARED'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- add_patient_passport_enc_version_column: 환자 여권번호 암호화 형식 열 추가
-- 여권번호가 암호화되었는지 구분하는 열이다
-- 비어 있으면 아직 암호화하지 않은 값이고 1이면 현재 암호화 형식이다
-- 앱이 저장할 때 여권번호와 같은 문장에서 함께 채운다
-- 이미 열이 있으면 아무것도 하지 않는다
-- ---
SET @version_column = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'passport_enc_version'
);
SET @ddl = IF(@version_column = 1,
    'SELECT 1',
    'ALTER TABLE patient ADD COLUMN passport_enc_version TINYINT NULL COMMENT ''여권번호 암호화 형식 비어 있으면 평문 1이면 현재 형식'', ALGORITHM = INSTANT');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- create_encryption_key_check_table: 암호화 키 확인 표 만들기
-- 앱이 쓰는 암호화 키와 블라인드 인덱스 키가 이 DB를 만든 키와 같은지 확인하는 행을 둔다
-- 행은 한 줄이고 앱이 새 DB에서만 자동으로 만든다
-- 기존 개인정보가 있는 DB는 운영자가 설정으로 명시해서 만든다
-- 이미 있는 행은 앱이 고치거나 지우지 않는다
-- 표가 이미 있으면 아무것도 하지 않는다
-- ---
CREATE TABLE IF NOT EXISTS encryption_key_check (
    check_name VARCHAR(50) NOT NULL COMMENT '확인 이름',
    encrypted_label VARCHAR(500) NOT NULL COMMENT '고정 문구를 암호화한 값',
    label_hmac VARCHAR(64) NOT NULL COMMENT '고정 문구의 블라인드 인덱스 값',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    PRIMARY KEY (check_name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '암호화 키 확인';
