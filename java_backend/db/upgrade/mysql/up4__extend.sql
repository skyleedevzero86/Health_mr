-- =============================================================================
-- extend: 업무 기능 구조 더하기
-- -----
-- 목적
-- - 통계 뷰와 업무 배정과 수납과 설문과 근태와 일정 구조를 더한다
-- 대상
-- - MySQL
-- 주의
-- - up1 rename 부터 up6 survey 까지 번호 순서로 실행한다
-- - 오류가 나면 바로 멈추고 원인을 고친 뒤 멈춘 파일부터 다시 실행한다
-- - 새 데이터베이스에는 실행하지 않는다 새 데이터베이스는 ms 묶음을 쓴다
-- - 실행하기 전에 데이터베이스를 백업하고 서버를 멈춘다
-- - 진단서 번호 중복과 제증명 수수료 표는 db 의 mysql 의 precheck 폴더의 점검을 먼저 돌린다
-- =============================================================================

-- ---
-- replace_analytics_treatment_daily_view: 진료 일별 통계 뷰에 기관 구분 열을 더한다
-- 기관별로 통계를 나누어 보여주기 위한 변경이다
-- 기존 열의 순서와 이름은 그대로 두고 맨 끝에 기관 구분 열만 추가한다
-- 기관 구분이 비어 있는 옛 진료는 어느 기관 통계에도 잡히지 않는다
-- ---
CREATE OR REPLACE VIEW analytics_treatment_daily AS
SELECT
    DATE(t.treatment_date) AS metric_date,
    COALESCE(d.department_name, t.treatment_dept, '미지정') AS department_name,
    COUNT(DISTINCT t.patient_no) AS patient_count,
    COUNT(*) AS treatment_count,
    COALESCE(SUM(COALESCE(p.total_medical_fee, 0)), 0) AS total_medical_fee,
    t.intt_cd AS intt_cd
FROM treatments t
LEFT JOIN department d
    ON d.id = t.department_id
LEFT JOIN (
    SELECT
        treatment_id,
        SUM(COALESCE(payment_total_amount, 0)) AS total_medical_fee
    FROM `payment`
    GROUP BY treatment_id
) p
    ON p.treatment_id = t.treatment_id
WHERE t.treatment_date IS NOT NULL
GROUP BY t.intt_cd, DATE(t.treatment_date), COALESCE(d.department_name, t.treatment_dept, '미지정');

-- ---
-- replace_analytics_payment_daily_view: 결제 일별 통계 뷰에 기관 구분 열을 더한다
-- 기관별로 통계를 나누어 보여주기 위한 변경이다
-- 기존 열의 순서와 이름은 그대로 두고 맨 끝에 기관 구분 열만 추가한다
-- 기관 구분이 비어 있는 옛 결제는 어느 기관 통계에도 잡히지 않는다
-- ---
CREATE OR REPLACE VIEW analytics_payment_daily AS
SELECT
    DATE(COALESCE(p.payment_date, p.created_date)) AS metric_date,
    COALESCE(p.payment_status, 'UNKNOWN') AS payment_status,
    COUNT(*) AS payment_count,
    COALESCE(SUM(COALESCE(p.payment_total_amount, 0)), 0) AS total_amount,
    COALESCE(
        SUM(
            CASE
                WHEN p.payment_status IN ('UNPAID', 'PARTIAL') THEN COALESCE(p.payment_remain_money, 0)
                ELSE 0
            END
        ),
        0
    ) AS unpaid_amount,
    p.intt_cd AS intt_cd
FROM `payment` p
WHERE COALESCE(p.payment_date, p.created_date) IS NOT NULL
GROUP BY p.intt_cd, DATE(COALESCE(p.payment_date, p.created_date)), COALESCE(p.payment_status, 'UNKNOWN');

-- ---
-- create_diagnosis_certificate_counter_table: 진단서 번호 카운터 표 만들기
-- 진단서 번호를 기관과 날짜마다 따로 발급하기 위한 표다
-- 번호를 받을 때 해당 줄을 잠그므로 동시에 발급해도 같은 번호가 나가지 않는다
-- 서버를 다시 켜도 번호가 처음으로 돌아가지 않는다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
-- 1. 카운터 표 만들기
-- 설명: 카운터 키는 기관 코드와 날짜를 세로선으로 이은 글자다
--       하루 값은 0부터 9999 까지만 허용한다

CREATE TABLE IF NOT EXISTS diagnosis_certificate_counter (
    counter_key   VARCHAR(40) NOT NULL COMMENT '기관 코드와 날짜를 이은 카운터 키',
    current_value INT         NOT NULL COMMENT '그날 마지막으로 발급한 순번',
    updated_at    DATETIME(6) NOT NULL COMMENT '마지막으로 값을 바꾼 시각',
    PRIMARY KEY (counter_key),
    CONSTRAINT chk_diagnosis_certificate_counter_range CHECK (current_value BETWEEN 0 AND 9999)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '진단서 번호 발급 카운터';

-- ---
-- add_diagnosis_certificate_institution_number_unique: 진단서 기관별 번호 유일 제약 더하기
-- 같은 기관 안에서는 진단서 번호가 겹치지 않도록 기관 코드와 번호를 묶어 막는다
-- 이미 있으면 아무것도 하지 않고 넘어간다 여러 번 실행해도 안전하다
-- 기존 자료에 같은 기관 같은 번호가 있으면 실패하므로 먼저 사전 검증 파일로 확인한다
-- 기관 코드가 비어 있는 줄은 이 제약으로 중복을 막지 못한다 사전 검증에서 따로 센다
-- 단독 제약을 지우기 전에 이 제약을 먼저 확보한다
-- ---
-- 1. 기관 코드와 번호를 묶은 유일 제약 더하기

SET @add_sql = (
    SELECT IF(
        EXISTS (SELECT 1 FROM information_schema.statistics
                WHERE table_schema = DATABASE()
                  AND table_name = 'diagnosis_certificate'
                  AND index_name = 'uk_diagnosis_certificate_institution_number'),
        'SELECT 1',
        'ALTER TABLE diagnosis_certificate ADD CONSTRAINT uk_diagnosis_certificate_institution_number UNIQUE (intt_cd, certificate_number)')
);

PREPARE add_stmt FROM @add_sql;
EXECUTE add_stmt;
DEALLOCATE PREPARE add_stmt;

-- ---
-- drop_diagnosis_certificate_number_unique: 진단서 번호 단독 유일 제약 없애기
-- 진단서 번호를 기관마다 따로 발급하므로 번호만으로 중복을 막는 제약이 있으면 없앤다
-- 서로 다른 기관이 같은 번호를 받을 수 있어야 하기 때문이다
-- 제약이 없으면 아무것도 하지 않고 넘어간다 여러 번 실행해도 안전하다
-- 번호 단독 제약만 지우고 다른 제약은 건드리지 않는다
-- 기관별 제약이 먼저 없으면 아무것도 지우지 않는다 그래서 반드시 앞 번호 파일을 먼저 실행한다
-- 실행 전에 사전 검증 파일의 두 번째 결과가 한 줄도 없는지 확인한다
-- 실행 뒤에는 인덱스 목록을 조회해 단독 제약이 없어졌는지 확인한다
-- ---
-- 1. 번호 열 하나만으로 된 유일 제약 찾아서 지우기
-- 설명: 열이 번호 하나뿐인 유일 제약만 대상으로 한다
--       기관과 번호를 함께 묶은 제약은 지우지 않는다

SET @drop_sql = (
    SELECT COALESCE(
        (SELECT CONCAT('ALTER TABLE diagnosis_certificate DROP INDEX `', s.index_name, '`')
         FROM information_schema.statistics s
         WHERE s.table_schema = DATABASE()
           AND s.table_name = 'diagnosis_certificate'
           AND s.non_unique = 0
           AND s.index_name <> 'PRIMARY'
           AND EXISTS (SELECT 1 FROM information_schema.statistics k
                       WHERE k.table_schema = DATABASE()
                         AND k.table_name = 'diagnosis_certificate'
                         AND k.index_name = 'uk_diagnosis_certificate_institution_number')
         GROUP BY s.index_name
         HAVING COUNT(*) = 1 AND MAX(s.column_name) = 'certificate_number'
         LIMIT 1),
        'SELECT 1')
);

PREPARE drop_stmt FROM @drop_sql;
EXECUTE drop_stmt;
DEALLOCATE PREPARE drop_stmt;

-- ---
-- create_education_course_table: 교육 과정 표 만들기
-- 직원이 받아야 하는 교육 과정을 기관마다 따로 담는 표다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS education_course (
    course_id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '교육 과정 번호',
    title              VARCHAR(200) NOT NULL COMMENT '교육 과정 이름',
    mandatory          TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '의무 교육 여부',
    due_date           DATE         NULL COMMENT '이수 기한',
    created_date       DATETIME(6)  NULL COMMENT '만든 시각',
    last_modified_date DATETIME(6)  NULL COMMENT '마지막으로 바꾼 시각',
    intt_cd            VARCHAR(10)  NULL COMMENT '기관 코드',
    PRIMARY KEY (course_id),
    KEY idx_education_course_institution (intt_cd, due_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '교육 과정';

-- ---
-- create_education_record_table: 교육 이수 기록 표 만들기
-- 직원이 낸 교육 이수 기록과 관리자의 확인 결과를 담는 표다
-- 한 직원은 한 과정에 기록을 하나만 가진다
-- 상태는 제출 확인 반려 중 하나다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS education_record (
    record_id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '이수 기록 번호',
    course_id          BIGINT       NOT NULL COMMENT '교육 과정 번호',
    user_id            BIGINT       NOT NULL COMMENT '제출한 직원 번호',
    completed_date     DATE         NOT NULL COMMENT '이수한 날짜',
    content            VARCHAR(1000) NULL COMMENT '이수 내용',
    status             VARCHAR(20)  NOT NULL COMMENT '제출 확인 반려 상태',
    reviewer_id        BIGINT       NULL COMMENT '확인한 사람 번호',
    reviewed_at        DATETIME(6)  NULL COMMENT '확인한 시각',
    reject_reason      VARCHAR(500) NULL COMMENT '반려 사유',
    created_date       DATETIME(6)  NULL COMMENT '만든 시각',
    last_modified_date DATETIME(6)  NULL COMMENT '마지막으로 바꾼 시각',
    intt_cd            VARCHAR(10)  NULL COMMENT '기관 코드',
    PRIMARY KEY (record_id),
    UNIQUE KEY uk_education_record_course_user (course_id, user_id),
    KEY idx_education_record_institution_status (intt_cd, status),
    CONSTRAINT fk_education_record_course FOREIGN KEY (course_id) REFERENCES education_course (course_id),
    CONSTRAINT chk_education_record_status CHECK (status IN ('SUBMITTED', 'CONFIRMED', 'REJECTED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '교육 이수 기록';

-- ---
-- add_board_end_date_column: 게시글 종료일 칸 더하기
-- 공지가 언제까지 보여야 하는지 적는 종료일 칸을 게시글 표에 더한다
-- 비어 있으면 종료일이 없는 글이다
-- 이미 칸이 있으면 아무것도 하지 않고 넘어간다
-- ---
SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'board'
      AND COLUMN_NAME = 'end_date'
);

SET @add_column = IF(
    @column_exists = 0,
    'ALTER TABLE board ADD COLUMN end_date DATE NULL COMMENT ''공지 종료일''',
    'SELECT 1'
);

PREPARE add_column_statement FROM @add_column;
EXECUTE add_column_statement;
DEALLOCATE PREPARE add_column_statement;

-- ---
-- add_board_type_manual_value: 게시판 종류에 업무 매뉴얼 더하기
-- 게시판 종류 칸에 업무 매뉴얼 값을 더한다
-- 기존 값 순서는 그대로 두고 맨 뒤에 더한다
-- 같은 문장을 여러 번 실행해도 결과가 같다
-- ---
ALTER TABLE board
    MODIFY COLUMN board_type ENUM('DEPARTMENT', 'GENERAL', 'NOTICE', 'MANUAL') NOT NULL;

-- ---
-- create_payment_recovery_attempt_table: 결제 복구 시도 기록 표 만들기
-- 진료가 끝났는데 결제가 없어 자동으로 다시 만들다 실패한 기록을 담는 표다
-- 진료 하나에 줄이 하나다
-- 실패 횟수가 정해진 한도에 닿으면 자동 복구 대상에서 빠지고 사람이 확인한다
-- 실패 원인에는 환자 정보를 넣지 않고 오류 종류 이름만 넣는다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS payment_recovery_attempt (
    treatment_id    BIGINT       NOT NULL COMMENT '진료 번호',
    intt_cd         VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    attempts        INT          NOT NULL COMMENT '실패한 횟수',
    last_error_type VARCHAR(200) NULL COMMENT '마지막 실패의 오류 종류',
    last_attempt_at DATETIME(6)  NOT NULL COMMENT '마지막으로 시도한 시각',
    PRIMARY KEY (treatment_id),
    KEY idx_payment_recovery_attempt_institution (intt_cd, attempts)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '결제 복구 시도 기록';

-- ---
-- add_treatment_called_at_column: 진료 호출 시각 칸 더하기
-- 대기 중인 환자를 호출한 시각을 적는 칸을 진료 표에 더한다
-- 비어 있으면 아직 호출하지 않은 진료다
-- 이미 칸이 있으면 아무것도 하지 않고 넘어간다
-- ---
SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'treatments'
      AND COLUMN_NAME = 'called_at'
);

SET @add_column = IF(
    @column_exists = 0,
    'ALTER TABLE treatments ADD COLUMN called_at DATETIME(6) NULL COMMENT ''환자 호출 시각''',
    'SELECT 1'
);

PREPARE add_column_statement FROM @add_column;
EXECUTE add_column_statement;
DEALLOCATE PREPARE add_column_statement;

-- ---
-- create_notification_table: 업무 알림 표 만들기
-- 예약 변경 진료실 호출 결제 복구 실패 같은 업무 알림을 받는 사람마다 한 줄씩 담는다
-- 알림 내용에는 환자 이름과 연락처와 주민등록번호를 넣지 않고 번호와 종류만 넣는다
-- 같은 사람에게 같은 중복 방지 키로는 한 번만 들어간다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS notification (
    notification_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '알림 번호',
    intt_cd           VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    recipient_user_id BIGINT       NOT NULL COMMENT '받는 직원 번호',
    notification_type VARCHAR(40)  NOT NULL COMMENT '알림 종류',
    title             VARCHAR(200) NOT NULL COMMENT '제목',
    body              VARCHAR(500) NULL COMMENT '내용',
    ref_type          VARCHAR(40)  NULL COMMENT '관련 업무 종류',
    ref_id            VARCHAR(40)  NULL COMMENT '관련 업무 번호',
    dedupe_key        VARCHAR(100) NOT NULL COMMENT '중복 방지 키',
    created_at        DATETIME(6)  NOT NULL COMMENT '만든 시각',
    read_at           DATETIME(6)  NULL COMMENT '읽은 시각',
    PRIMARY KEY (notification_id),
    UNIQUE KEY uk_notification_recipient_dedupe (recipient_user_id, dedupe_key),
    KEY idx_notification_recipient (intt_cd, recipient_user_id, read_at, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '업무 알림';

-- ---
-- create_work_task_table: 업무 배정 표 만들기
-- 직원에게 배정하는 업무를 한 줄씩 담는다
-- 제목과 설명에는 환자 이름과 연락처와 주민등록번호를 넣지 않는다
-- 열린 업무는 같은 관련 업무로 두 번 만들 수 없다
-- 완료하면 열린 업무 키를 비워 같은 관련 업무로 다시 만들 수 있다
-- 버전 칸은 동시에 고치는 것을 막는 데 쓴다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS work_task (
    task_id          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '업무 번호',
    intt_cd          VARCHAR(10)   NOT NULL COMMENT '기관 코드',
    task_type        VARCHAR(30)   NOT NULL COMMENT '업무 유형',
    title            VARCHAR(200)  NOT NULL COMMENT '제목',
    description      VARCHAR(1000) NULL COMMENT '설명',
    priority         VARCHAR(10)   NOT NULL COMMENT '우선순위',
    status           VARCHAR(20)   NOT NULL COMMENT '상태',
    assignee_user_id BIGINT        NULL COMMENT '담당 직원 번호',
    department_id    BIGINT        NULL COMMENT '담당 부서 번호',
    ref_type         VARCHAR(30)   NULL COMMENT '관련 업무 종류',
    ref_id           VARCHAR(40)   NULL COMMENT '관련 업무 번호',
    open_ref_key     VARCHAR(120)  NULL COMMENT '열린 업무 키 완료하면 비운다',
    due_at           DATETIME(6)   NULL COMMENT '처리 기한',
    created_by       BIGINT        NOT NULL COMMENT '등록한 직원 번호',
    created_at       DATETIME(6)   NOT NULL COMMENT '등록 시각',
    updated_at       DATETIME(6)   NOT NULL COMMENT '마지막 변경 시각',
    completed_at     DATETIME(6)   NULL COMMENT '완료 시각',
    version          BIGINT        NOT NULL DEFAULT 0 COMMENT '변경 버전',
    PRIMARY KEY (task_id),
    UNIQUE KEY uk_work_task_open_ref (intt_cd, open_ref_key),
    KEY idx_work_task_status (intt_cd, status, priority, due_at),
    KEY idx_work_task_assignee (intt_cd, assignee_user_id, status),
    KEY idx_work_task_department (intt_cd, department_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '업무 배정';

-- ---
-- create_work_task_history_table: 업무 변경 이력 표 만들기
-- 업무가 바뀔 때마다 한 줄씩 덧붙이는 이력이다
-- 고치거나 지우지 않고 덧붙이기만 한다
-- 사유에는 환자 이름과 연락처와 주민등록번호를 넣지 않는다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS work_task_history (
    history_id    BIGINT       NOT NULL AUTO_INCREMENT COMMENT '이력 번호',
    task_id       BIGINT       NOT NULL COMMENT '업무 번호',
    intt_cd       VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    action        VARCHAR(20)  NOT NULL COMMENT '변경 종류',
    from_status   VARCHAR(20)  NULL COMMENT '이전 상태',
    to_status     VARCHAR(20)  NOT NULL COMMENT '변경 뒤 상태',
    from_assignee BIGINT       NULL COMMENT '이전 담당 직원 번호',
    to_assignee   BIGINT       NULL COMMENT '새 담당 직원 번호',
    reason        VARCHAR(200) NULL COMMENT '사유',
    actor_user_id BIGINT       NOT NULL COMMENT '바꾼 직원 번호',
    created_at    DATETIME(6)  NOT NULL COMMENT '변경 시각',
    PRIMARY KEY (history_id),
    KEY idx_work_task_history_task (task_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '업무 변경 이력';

-- ---
-- create_finance_permission_grant_table: 재무 권한 부여 표를 만든다
-- 같은 기관 같은 사용자 같은 권한의 유효한 부여는 하나만 둔다
-- 회수하면 유효 표시를 비워 다시 부여할 수 있게 한다
-- ---
CREATE TABLE IF NOT EXISTS finance_permission_grant (
    grant_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    user_id BIGINT NOT NULL,
    permission VARCHAR(40) NOT NULL,
    active_marker INT NULL,
    granted_by BIGINT NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    grant_reason VARCHAR(200) NOT NULL,
    revoked_by BIGINT NULL,
    revoked_at DATETIME(6) NULL,
    PRIMARY KEY (grant_id),
    CONSTRAINT uk_finance_permission_grant_active UNIQUE (intt_cd, user_id, permission, active_marker)
);

-- ---
-- create_finance_permission_denial_table: 재무 권한 거부 기록 표를 만든다
-- 같은 날 같은 거부는 한 줄에 모아 횟수와 처음 시각과 마지막 시각을 남긴다
-- 개인정보와 인증 정보 원문은 저장하지 않는다
-- ---
CREATE TABLE IF NOT EXISTS finance_permission_denial (
    denial_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    user_id BIGINT NOT NULL,
    permission VARCHAR(40) NOT NULL,
    denied_on DATE NOT NULL,
    attempt_count BIGINT NOT NULL,
    first_denied_at DATETIME(6) NOT NULL,
    last_denied_at DATETIME(6) NOT NULL,
    PRIMARY KEY (denial_id),
    CONSTRAINT uk_finance_permission_denial_day UNIQUE (intt_cd, user_id, permission, denied_on)
);

-- ---
-- add_medical_document_institution_column: 의료 문서 기관 코드 칸 더하기
-- 문서가 어느 기관의 것인지 적는 칸을 의료 문서 표에 더한다
-- 이 칸이 없으면 다른 기관 사람이 문서 번호만 알아도 읽을 수 있었다
-- 칸은 비워 둔 채로 더하고 값은 다음 파일에서 채운다
-- 이미 칸이나 색인이 있으면 아무것도 하지 않고 넘어간다
-- ---
SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'medical_documents'
      AND COLUMN_NAME = 'intt_cd'
);

SET @add_column = IF(
    @column_exists = 0,
    'ALTER TABLE medical_documents ADD COLUMN intt_cd VARCHAR(10) NULL COMMENT ''기관 코드 비어 있으면 기관을 알 수 없는 문서''',
    'SELECT 1'
);

PREPARE add_column_statement FROM @add_column;
EXECUTE add_column_statement;
DEALLOCATE PREPARE add_column_statement;

SET @index_exists = (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'medical_documents'
      AND INDEX_NAME = 'idx_medical_documents_institution'
);

SET @add_index = IF(
    @index_exists = 0,
    'ALTER TABLE medical_documents ADD KEY idx_medical_documents_institution (intt_cd, document_id)',
    'SELECT 1'
);

PREPARE add_index_statement FROM @add_index;
EXECUTE add_index_statement;
DEALLOCATE PREPARE add_index_statement;

-- ---
-- create_certificate_fee_table: 제증명 수수료 표 만들기
-- 진단서 같은 제증명을 발급할 때 받는 수수료를 한 건씩 적는 표이다
-- 진료비 수납 표와는 따로 둔다
-- 청구 금액과 정책 버전은 청구한 때의 값을 그대로 남겨 나중에 정책이 바뀌어도 변하지 않는다
-- 수납 기록은 직원이 입력한 값이며 외부 결제 시스템에서 확인한 것이 아니다
-- 환불이 필요한 건은 환불 필요 표시만 하고 실제 환불 전에는 환불 완료로 바꾸지 않는다
-- 미납 청구를 취소하면 같은 진단서에 새 청구를 만들 수 있으며 유효한 청구는 하나만 둔다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS certificate_fee (
    fee_id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '수수료 번호',
    intt_cd            VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    doc_type           VARCHAR(30)  NOT NULL COMMENT '문서 종류',
    certificate_id     BIGINT       NOT NULL COMMENT '진단서 번호',
    certificate_number VARCHAR(40)  NOT NULL COMMENT '진단서 발급번호',
    patient_no         BIGINT       NOT NULL COMMENT '환자 번호',
    billed_amount      BIGINT       NOT NULL COMMENT '청구 금액',
    policy_version     VARCHAR(40)  NOT NULL COMMENT '청구 때 적용한 정책 버전',
    status             VARCHAR(20)  NOT NULL COMMENT '상태',
    payment_method     VARCHAR(20)  NULL COMMENT '결제 수단',
    approval_number    VARCHAR(40)  NULL COMMENT '승인 번호',
    active_key         VARCHAR(80)  NULL COMMENT '유효한 청구 키 취소되면 비움 같은 진단서에 유효한 청구는 하나만',
    paid_amount        BIGINT       NULL COMMENT '수납 금액 청구 금액과 같아야 함',
    payment_source     VARCHAR(20)  NULL COMMENT '수납 기록 출처 직원이 직접 입력하면 수동 입력',
    verification_status VARCHAR(30) NULL COMMENT '외부 결제 확인 상태 연동 전에는 외부 확인 안 됨',
    approval_key       VARCHAR(120) NULL COMMENT '같은 기관 같은 수단 같은 날 승인 번호 중복 방지 키',
    refund_required    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '환불 필요 표시 환불 완료가 아님',
    refund_required_at DATETIME(6)  NULL COMMENT '환불 필요로 표시한 시각',
    refund_required_reason VARCHAR(200) NULL COMMENT '환불 필요 사유',
    paid_by            BIGINT       NULL COMMENT '수납한 직원 번호',
    paid_at            DATETIME(6)  NULL COMMENT '수납 시각',
    closed_by          BIGINT       NULL COMMENT '취소 면제 환불을 처리한 직원 번호',
    closed_at          DATETIME(6)  NULL COMMENT '취소 면제 환불 시각',
    close_reason       VARCHAR(200) NULL COMMENT '취소 면제 환불 사유',
    version            BIGINT       NOT NULL COMMENT '변경 확인용 버전',
    created_by         BIGINT       NOT NULL COMMENT '청구한 직원 번호',
    created_at         DATETIME(6)  NOT NULL COMMENT '청구 시각',
    PRIMARY KEY (fee_id),
    UNIQUE KEY uk_certificate_fee_active (active_key),
    KEY idx_certificate_fee_certificate (intt_cd, doc_type, certificate_id),
    UNIQUE KEY uk_certificate_fee_approval (approval_key),
    KEY idx_certificate_fee_patient (intt_cd, patient_no),
    KEY idx_certificate_fee_refund (intt_cd, status, refund_required)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '제증명 수수료';

-- ---
-- create_parking_exemption_pass_table: 주차 면제권 표 만들기
-- 진단서를 발급받은 환자에게 주는 주차 면제권을 한 건씩 적는 표이다
-- 실제 주차 요금은 계산하지 않고 외부 주차 시스템과도 연결하지 않는다
-- 차량번호는 암호문으로만 저장하고 중복 확인용 값은 기관 코드가 섞인 해시이다
-- 유일 키 세 개가 한 진단서에 한 번 그리고 같은 날 같은 환자와 같은 차량에 한 번을 지킨다
-- 끝난 면제권은 날짜 키를 비워서 같은 날 다른 진단서로 다시 받을 수 있게 하지만
-- 사용 완료 면제권은 날짜 키를 유지해서 같은 날 다시 받지 못하게 한다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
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

-- ---
-- create_parking_exemption_incident_table: 주차 면제권 이상 처리 기록 표 만들기
-- 이미 사용한 면제권의 진단서나 수수료가 나중에 취소되거나 환불된 경우를 적는 표이다
-- 사용 완료 면제권은 바꾸지 않고 이 표에만 한 줄을 덧붙인다
-- 같은 면제권에 같은 종류는 한 번만 적는다
-- 이미 있으면 아무것도 하지 않고 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS parking_exemption_incident (
    incident_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '이상 처리 번호',
    intt_cd       VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    pass_id       BIGINT       NOT NULL COMMENT '면제권 번호',
    incident_type VARCHAR(40)  NOT NULL COMMENT '이상 종류',
    detail        VARCHAR(200) NULL COMMENT '내용',
    created_at    DATETIME(6)  NOT NULL COMMENT '기록 시각',
    PRIMARY KEY (incident_id),
    UNIQUE KEY uk_parking_incident_pass_type (pass_id, incident_type),
    KEY idx_parking_incident_institution (intt_cd, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '주차 면제권 이상 처리 기록';

-- ---
-- create_survey_table: 설문 표를 만든다
-- 설문은 기관에 속하며 환자용과 직원용을 구분한다
-- 상태는 작성 중에서 진행 중을 거쳐 종료로만 바뀐다
-- ---
CREATE TABLE IF NOT EXISTS survey (
    survey_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    survey_type VARCHAR(10) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(1000) NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (survey_id),
    KEY idx_survey_search (intt_cd, survey_type, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_survey_question_table: 설문 문항 표를 만든다
-- 한 설문 안에서 순서는 겹치지 않는다
-- ---
CREATE TABLE IF NOT EXISTS survey_question (
    question_id BIGINT NOT NULL AUTO_INCREMENT,
    survey_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    sort_no INT NOT NULL,
    question_type VARCHAR(10) NOT NULL,
    content VARCHAR(500) NOT NULL,
    required BOOLEAN NOT NULL,
    PRIMARY KEY (question_id),
    CONSTRAINT uk_survey_question_order UNIQUE (survey_id, sort_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_survey_choice_table: 객관식 문항의 선택지 표를 만든다
-- 한 문항 안에서 순서는 겹치지 않는다
-- ---
CREATE TABLE IF NOT EXISTS survey_choice (
    choice_id BIGINT NOT NULL AUTO_INCREMENT,
    question_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    sort_no INT NOT NULL,
    content VARCHAR(200) NOT NULL,
    PRIMARY KEY (choice_id),
    CONSTRAINT uk_survey_choice_order UNIQUE (question_id, sort_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_survey_target_table: 설문 대상 표를 만든다
-- 환자 번호나 직원 번호만 담고 이름과 연락처는 담지 않는다
-- 한 설문에 같은 대상은 한 번만 넣는다
-- ---
CREATE TABLE IF NOT EXISTS survey_target (
    target_id BIGINT NOT NULL AUTO_INCREMENT,
    survey_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    target_ref BIGINT NOT NULL,
    assignee_user_id BIGINT NULL,
    status VARCHAR(10) NOT NULL,
    answered_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (target_id),
    CONSTRAINT uk_survey_target UNIQUE (survey_id, target_ref),
    KEY idx_survey_target_assignee (intt_cd, assignee_user_id, status),
    KEY idx_survey_target_ref (intt_cd, target_ref, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_survey_answer_table: 설문 응답 표를 만든다
-- 글로 쓴 응답은 암호문으로 저장한다
-- 한 대상의 같은 문항 같은 선택은 한 번만 저장한다
-- ---
CREATE TABLE IF NOT EXISTS survey_answer (
    answer_id BIGINT NOT NULL AUTO_INCREMENT,
    target_id BIGINT NOT NULL,
    survey_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    choice_no INT NOT NULL,
    scale_value INT NULL,
    text_value TEXT NULL,
    PRIMARY KEY (answer_id),
    CONSTRAINT uk_survey_answer UNIQUE (target_id, question_id, choice_no),
    KEY idx_survey_answer_survey (intt_cd, survey_id, question_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_survey_manager_grant_table: 설문 관리 권한 표를 만든다
-- 직원 역할만으로는 설문을 관리할 수 없고 기관별로 따로 부여한 사람만 관리한다
-- 회수하면 유효 표시를 비워 같은 사람에게 다시 부여할 수 있게 한다
-- ---
CREATE TABLE IF NOT EXISTS survey_manager_grant (
    grant_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    user_id BIGINT NOT NULL,
    active_marker INT NULL,
    granted_by BIGINT NOT NULL,
    reason VARCHAR(200) NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    revoked_by BIGINT NULL,
    revoked_at DATETIME(6) NULL,
    PRIMARY KEY (grant_id),
    CONSTRAINT uk_survey_manager_active UNIQUE (intt_cd, user_id, active_marker)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_check_in_rejection_table: 의사가 배정을 거절한 기록 표를 만든다
-- 거절한 의사에게 같은 환자를 다시 배정하지 않으려고 남긴다
-- ---
CREATE TABLE IF NOT EXISTS check_in_rejection (
    rejection_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    check_in_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rejected_at DATETIME(6) NOT NULL,
    PRIMARY KEY (rejection_id),
    CONSTRAINT uk_check_in_rejection UNIQUE (check_in_id, user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_doctor_nurse_table: 의사별 담당 간호사 표를 만든다
-- 의사가 자기 업무를 돕는 간호사를 고르면 환자 배정 알림이 그 간호사에게 간다
-- ---
CREATE TABLE IF NOT EXISTS doctor_nurse (
    doctor_nurse_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    doctor_id BIGINT NOT NULL,
    nurse_id BIGINT NOT NULL,
    PRIMARY KEY (doctor_nurse_id),
    CONSTRAINT uk_doctor_nurse UNIQUE (intt_cd, doctor_id, nurse_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_check_in_assignment_history_table: 환자 배정과 거절과 다시 배정한 기록 표를 만든다
-- 누가 언제 어느 의사에게 배정했는지 나중에 확인할 수 있게 남긴다
-- ---
CREATE TABLE IF NOT EXISTS check_in_assignment_history (
    history_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    check_in_id BIGINT NOT NULL,
    doctor_id BIGINT NULL,
    actor_id BIGINT NULL,
    action VARCHAR(20) NOT NULL,
    reason VARCHAR(200) NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (history_id),
    KEY idx_assignment_history_check_in (check_in_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_check_in_reassign_grant_table: 환자 다시 배정 권한 표를 만든다
-- 관리자 역할만으로는 다시 배정할 수 없고 기관별로 따로 부여한 사람만 할 수 있다
-- 회수하면 유효 표시를 비워 같은 사람에게 다시 부여할 수 있게 한다
-- ---
CREATE TABLE IF NOT EXISTS check_in_reassign_grant (
    grant_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    user_id BIGINT NOT NULL,
    active_marker INT NULL,
    granted_by BIGINT NOT NULL,
    reason VARCHAR(200) NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    revoked_by BIGINT NULL,
    revoked_at DATETIME(6) NULL,
    PRIMARY KEY (grant_id),
    CONSTRAINT uk_check_in_reassign_grant_active UNIQUE (intt_cd, user_id, active_marker)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- create_payment_transaction_table: 수납에서 실제로 받은 돈과 돌려준 돈을 한 건씩 남기는 표를 만든다
-- 남긴 기록은 고치거나 지우지 않는다
-- 같은 수납에서 같은 요청 번호는 한 번만 남는다
-- ---
CREATE TABLE IF NOT EXISTS payment_transaction (
    transaction_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NULL,
    payment_id BIGINT NOT NULL,
    transaction_type VARCHAR(10) NOT NULL,
    amount BIGINT NOT NULL,
    payment_method VARCHAR(20) NULL,
    approval_number VARCHAR(50) NULL,
    request_key VARCHAR(100) NULL,
    actor_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (transaction_id),
    CONSTRAINT uk_payment_transaction_request UNIQUE (payment_id, request_key)
);

-- ---
-- add_payment_received_checked_column: 받은 금액이 실제 처리로 확인된 수납인지 표시하는 칸을 더한다
-- 이미 있던 수납은 확인되지 않은 상태로 둔다
-- ---
SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'received_checked');
SET @statement := IF(@column_count = 0, 'ALTER TABLE payment ADD COLUMN received_checked BIT(1) NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_payment_completion_notified_column: 수납 완료 안내를 보낸 시각을 남기는 칸을 더한다
-- ---
SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'completion_notified_at');
SET @statement := IF(@column_count = 0, 'ALTER TABLE payment ADD COLUMN completion_notified_at DATETIME(6) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_payment_calculation_basis_columns: 수납을 등록할 때 쓴 본인부담 비율과 계약 할인 비율을 남기는 칸을 더한다
-- 이미 있던 수납은 값을 채우지 않는다
-- ---
SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'self_pay_rate');
SET @statement := IF(@column_count = 0, 'ALTER TABLE payment ADD COLUMN self_pay_rate DOUBLE NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'contract_discount_rate');
SET @statement := IF(@column_count = 0, 'ALTER TABLE payment ADD COLUMN contract_discount_rate BIGINT NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- create_payment_recalculation_issue_table: 다시 계산하지 못한 수납을 남기는 표를 만든다
-- 수납 한 건에 한 줄만 두고 다시 실패하면 같은 줄을 고친다
-- ---
CREATE TABLE IF NOT EXISTS payment_recalculation_issue (
    issue_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NULL,
    payment_id BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    reason VARCHAR(30) NOT NULL,
    status VARCHAR(10) NOT NULL,
    failure_count INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    resolved_at DATETIME(6) NULL,
    PRIMARY KEY (issue_id),
    CONSTRAINT uk_payment_recalculation_issue_payment UNIQUE (payment_id)
);

-- ---
-- add_examination_record_cancel_columns: 검사 기록은 지우지 않고 취소 표시만 남긴다
-- 검사 결과와 검사 일지와 혈액형 기록에 취소 시각과 취소한 사람과 취소 사유를 더한다
-- 이미 있는 칸은 건너뛰므로 여러 번 실행해도 된다
-- ---
SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'cancelled_at');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_result ADD COLUMN cancelled_at DATETIME(6) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'cancelled_by');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_result ADD COLUMN cancelled_by BIGINT NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'cancel_reason');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_result ADD COLUMN cancel_reason VARCHAR(200) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'cancelled_at');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_journal ADD COLUMN cancelled_at DATETIME(6) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'cancelled_by');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_journal ADD COLUMN cancelled_by BIGINT NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'cancel_reason');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_journal ADD COLUMN cancel_reason VARCHAR(200) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'cancelled_at');
SET @statement := IF(@column_count = 0, 'ALTER TABLE blood_bank ADD COLUMN cancelled_at DATETIME(6) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'cancelled_by');
SET @statement := IF(@column_count = 0, 'ALTER TABLE blood_bank ADD COLUMN cancelled_by BIGINT NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'cancel_reason');
SET @statement := IF(@column_count = 0, 'ALTER TABLE blood_bank ADD COLUMN cancel_reason VARCHAR(200) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_attendance_type_treatment_value: 근태 종류에 진료를 더한다
-- 이미 저장된 근태 기록은 바뀌지 않는다
-- 여러 번 실행해도 결과가 같다
-- ---
ALTER TABLE attendance
    MODIFY COLUMN attendance_type ENUM('AWAY', 'CHECK_IN', 'CHECK_OUT', 'EDUCATION', 'FIELD_WORK', 'MEAL', 'TREATMENT') NOT NULL;

-- ---
-- add_attendance_latest_index: 직원별 마지막 근태를 빨리 찾도록 색인을 더한다
-- 저장된 근태 기록은 바뀌지 않는다
-- 같은 이름의 색인이 이미 있으면 넘어간다
-- ---
SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'attendance'
      AND index_name = 'idx_attendance_latest'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_attendance_latest ON attendance (intt_cd, user_id, attendance_type, attendance_time)',
    'SELECT ''색인 idx_attendance_latest 가 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- create_shared_favorite_table: 병원마다 직원이 함께 쓰는 즐겨찾기 표를 만든다
-- 고른 권한을 가진 직원에게만 보이도록 권한마다 한 줄을 둔다
-- ---
CREATE TABLE IF NOT EXISTS shared_favorite (
    favorite_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NULL,
    role_type VARCHAR(20) NOT NULL,
    menu_key VARCHAR(50) NOT NULL,
    created_date DATETIME(6) NULL,
    last_modified_date DATETIME(6) NULL,
    PRIMARY KEY (favorite_id),
    CONSTRAINT uk_shared_favorite_menu UNIQUE (intt_cd, role_type, menu_key)
);

-- ---
-- create_unhandled_notification_table: 받을 직원이 없거나 보내지 못한 업무 알림을 남기는 표를 만든다
-- 시스템 관리자가 운영 화면에서 보고 처리한다
-- 환자 이름과 연락처와 주민등록번호는 넣지 않고 업무 번호만 넣는다
-- 같은 병원의 같은 알림은 한 번만 남긴다
-- ---
CREATE TABLE IF NOT EXISTS unhandled_notification (
    unhandled_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    reason VARCHAR(20) NOT NULL,
    title VARCHAR(200) NOT NULL,
    ref_type VARCHAR(40) NOT NULL,
    ref_id VARCHAR(40) NOT NULL,
    dedupe_key VARCHAR(100) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    resolved_at DATETIME(6) NULL,
    resolved_by BIGINT NULL,
    PRIMARY KEY (unhandled_id),
    CONSTRAINT uk_unhandled_notification_dedupe UNIQUE (intt_cd, dedupe_key),
    INDEX idx_unhandled_notification_open (resolved_at, intt_cd, created_at)
);

-- ---
-- add_check_in_reservation_column: 접수에 예약 번호 칸 더하기
-- 접수가 어느 예약으로 온 것인지 적는 칸을 접수 표에 더한다
-- 날짜와 진료과로 짐작하면 다른 예약이 완료될 수 있어서 번호를 직접 적는다
-- 예약 없이 온 접수는 비워 둔다
-- 이미 있는 접수는 짐작해서 채우지 않고 비워 둔다
-- 취소하지 않은 접수는 예약 하나에 하나만 있을 수 있다
-- 이미 칸이나 색인이 있으면 아무것도 하지 않고 넘어간다
-- ---
SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'check_in'
      AND COLUMN_NAME = 'reservation_id'
);

SET @add_column = IF(
    @column_exists = 0,
    'ALTER TABLE check_in ADD COLUMN reservation_id BIGINT NULL COMMENT ''예약 번호 예약 없이 온 접수는 비워 둔다''',
    'SELECT 1'
);

PREPARE add_column_statement FROM @add_column;
EXECUTE add_column_statement;
DEALLOCATE PREPARE add_column_statement;

SET @index_exists = (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'check_in'
      AND INDEX_NAME = 'uk_checkin_reservation'
);

SET @add_index = IF(
    @index_exists = 0,
    'ALTER TABLE check_in ADD UNIQUE KEY uk_checkin_reservation (reservation_id, dup_slot)',
    'SELECT 1'
);

PREPARE add_index_statement FROM @add_index;
EXECUTE add_index_statement;
DEALLOCATE PREPARE add_index_statement;

-- ---
-- add_check_in_reservation_foreign_key: 접수의 예약 번호가 실제 예약만 가리키게 하기
-- 없는 예약 번호가 접수에 적히지 않도록 접수 표와 예약 표를 묶는다
-- 접수가 가리키는 예약은 지울 수 없다
-- 이미 묶여 있으면 아무것도 하지 않고 넘어간다
-- ---
SET @key_exists = (
    SELECT COUNT(*)
    FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME = 'check_in'
      AND CONSTRAINT_NAME = 'fk_check_in_reservation'
);

SET @add_key = IF(
    @key_exists = 0,
    'ALTER TABLE check_in ADD CONSTRAINT fk_check_in_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id)',
    'SELECT 1'
);

PREPARE add_key_statement FROM @add_key;
EXECUTE add_key_statement;
DEALLOCATE PREPARE add_key_statement;

-- ---
-- create_token_revocation_table: 토큰 폐기 기록 표 만들기
-- 로그아웃하거나 정지한 로그인을 다시 쓰지 못하게 적어 둔다
-- 요청이 올 때마다 이 표를 보고 거절할지 정한다
-- 토큰 내용은 적지 않고 로그인마다 새로 만든 번호만 적는다
-- 기한이 지난 줄은 매일 새벽에 지운다
-- 이미 표가 있으면 아무것도 하지 않는다
-- ---
CREATE TABLE IF NOT EXISTS token_revocation (
    revocation_key  VARCHAR(40) NOT NULL COMMENT 'S 로 시작하면 로그인 번호 U 로 시작하면 직원 번호',
    user_id         BIGINT      NOT NULL COMMENT '직원 번호',
    revoked_at_ms   BIGINT      NOT NULL COMMENT '폐기한 시각 1970년부터 센 밀리초',
    expires_at_ms   BIGINT      NOT NULL COMMENT '이 줄을 지워도 되는 시각 1970년부터 센 밀리초',
    PRIMARY KEY (revocation_key),
    KEY idx_token_revocation_expires (expires_at_ms)
) COMMENT = '토큰 폐기 기록';

-- ---
-- create_work_site_table: 업무 사이트 표 만들기
-- 업무에 도움이 되는 사이트의 이름과 주소를 병원마다 적어 둔다
-- 등록한 사이트는 그 병원의 즐겨찾기에 나온다
-- 예전 즐겨찾기 표와 그 안의 자료는 건드리지 않는다
-- 이미 표가 있으면 아무것도 하지 않는다
-- ---
CREATE TABLE IF NOT EXISTS work_site (
    site_id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '사이트 번호',
    intt_cd            VARCHAR(10)  NOT NULL COMMENT '병원 코드',
    site_name          VARCHAR(50)  NOT NULL COMMENT '화면에 보이는 이름',
    site_url           VARCHAR(500) NOT NULL COMMENT '사이트 주소',
    created_date       DATETIME(6)  NULL COMMENT '등록한 때',
    last_modified_date DATETIME(6)  NULL COMMENT '마지막으로 바꾼 때',
    PRIMARY KEY (site_id),
    KEY idx_work_site_institution (intt_cd, site_id)
) COMMENT = '업무 사이트';

-- ---
-- create_work_site_role_table: 업무 사이트를 볼 권한 표 만들기
-- 사이트마다 어느 권한의 직원에게 보일지 적어 둔다
-- 한 사이트를 여러 권한에 보이려면 권한마다 한 줄을 둔다
-- 이미 표가 있으면 아무것도 하지 않는다
-- ---
CREATE TABLE IF NOT EXISTS work_site_role (
    site_id   BIGINT      NOT NULL COMMENT '사이트 번호',
    role_type VARCHAR(20) NOT NULL COMMENT '볼 수 있는 권한',
    PRIMARY KEY (site_id, role_type),
    CONSTRAINT fk_work_site_role_site FOREIGN KEY (site_id) REFERENCES work_site (site_id)
) COMMENT = '업무 사이트를 볼 권한';

-- ---
-- create_work_schedule_table: 내 일정 표 만들기
-- 직원이 스스로 적는 개인 일정과 교육 일정과 출장 일정을 담는다
-- 적은 사람만 볼 수 있고 병원마다 따로 담는다
-- 휴진과 진료 예약은 이미 다른 표에 있으므로 여기에 담지 않는다
-- 여기에 적어도 출근이나 퇴근 같은 근태는 바뀌지 않는다
-- 취소한 일정은 지우지 않고 취소한 때를 적어 둔다
-- 이미 표가 있으면 아무것도 하지 않는다
-- ---
CREATE TABLE IF NOT EXISTS work_schedule (
    schedule_id        BIGINT       NOT NULL AUTO_INCREMENT COMMENT '일정 번호',
    intt_cd            VARCHAR(10)  NOT NULL COMMENT '병원 코드',
    user_id            BIGINT       NOT NULL COMMENT '일정을 적은 직원 번호',
    schedule_type      VARCHAR(20)  NOT NULL COMMENT '개인과 교육과 출장 구분',
    title              VARCHAR(100) NOT NULL COMMENT '제목',
    place              VARCHAR(100) NULL COMMENT '장소',
    memo               VARCHAR(500) NULL COMMENT '메모',
    start_at           DATETIME(6)  NOT NULL COMMENT '시작하는 때',
    end_at             DATETIME(6)  NOT NULL COMMENT '끝나는 때',
    cancelled_at       DATETIME(6)  NULL COMMENT '취소한 때',
    created_date       DATETIME(6)  NULL COMMENT '등록한 때',
    last_modified_date DATETIME(6)  NULL COMMENT '마지막으로 바꾼 때',
    PRIMARY KEY (schedule_id),
    KEY idx_work_schedule_owner (intt_cd, user_id, start_at)
) COMMENT = '내 일정';

-- ---
-- create_leave_history_table: 휴진 처리 이력 표 만들기
-- 휴진을 승인하거나 거절하거나 승인을 취소할 때마다 한 줄씩 쌓는다
-- 누가 언제 처리했는지와 취소한 까닭을 남긴다
-- 한 번 적은 줄은 고치거나 지우지 않는다
-- 이 표를 만들기 전에 처리한 휴진은 감사 기록에서만 볼 수 있다
-- 이미 표가 있으면 아무것도 하지 않는다
-- ---
CREATE TABLE IF NOT EXISTS leave_history (
    history_id  BIGINT       NOT NULL AUTO_INCREMENT COMMENT '이력 번호',
    intt_cd     VARCHAR(10)  NOT NULL COMMENT '병원 코드',
    leave_id    BIGINT       NOT NULL COMMENT '휴진 번호',
    action      VARCHAR(20)  NOT NULL COMMENT '승인과 거절과 취소 구분',
    actor_id    BIGINT       NOT NULL COMMENT '처리한 직원 번호',
    reason      VARCHAR(200) NULL COMMENT '취소한 까닭',
    occurred_at DATETIME(6)  NOT NULL COMMENT '처리한 때',
    PRIMARY KEY (history_id),
    KEY idx_leave_history_leave (leave_id)
) COMMENT = '휴진 처리 이력';

-- ---
-- add_payment_created_date_index: 청구 통계가 최근 등록일의 수납만 빨리 찾도록 색인을 더한다
-- 더한 날 2026년 12월 28일
-- 바꾸는 것은 색인 하나이고 저장된 기록은 바뀌지 않는다
-- 먼저 실행할 것은 up1 과 up2 이다
-- 같은 이름의 색인이 이미 있으면 넘어간다
-- ---
SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'payment'
      AND index_name = 'idx_payment_created_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_payment_created_date ON payment (created_date)',
    'SELECT ''색인 idx_payment_created_date 가 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- add_payment_transaction_created_at_index: 수납 거래 통계가 최근 거래만 빨리 찾도록 색인을 더한다
-- 더한 날 2026년 12월 28일
-- 바꾸는 것은 색인 하나이고 저장된 기록은 바뀌지 않는다
-- 먼저 실행할 것은 이 파일의 create_payment_transaction_table 이다
-- 같은 이름의 색인이 이미 있으면 넘어간다
-- ---
SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'payment_transaction'
      AND index_name = 'idx_payment_transaction_created_at'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_payment_transaction_created_at ON payment_transaction (created_at)',
    'SELECT ''색인 idx_payment_transaction_created_at 가 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- create_statistics_result_use_tables: 수납 통계 결과를 읽는 요청을 표시하는 표 셋을 만든다
-- 더한 날 2026년 12월 28일
-- 바꾸는 것은 새 표 셋과 정리 문 한 줄이고 이미 있는 표와 기록은 바뀌지 않는다
-- 먼저 실행할 것은 없고 앱을 새로 배포하기 전에 실행한다
-- 표와 줄이 이미 있으면 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS statistics_cleanup_gate (
    basis VARCHAR(100) NOT NULL COMMENT '수납 통계를 세는 기준 이름',
    auto_enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '자동 정리를 켰는지 나타내며 처음은 끔',
    stop_reason VARCHAR(200) DEFAULT NULL COMMENT '자동 정리를 멈춘 까닭',
    changed_at DATETIME(6) NOT NULL COMMENT '마지막으로 바꾼 시각',
    PRIMARY KEY (basis)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '수납 통계 정리 문';

CREATE TABLE IF NOT EXISTS statistics_result_use (
    use_id CHAR(36) NOT NULL COMMENT '요청마다 붙는 표시 번호이고 ClickHouse 조회 번호의 앞부분이다',
    result_no BIGINT UNSIGNED NOT NULL COMMENT '읽는 결과 번호',
    app_run CHAR(36) NOT NULL COMMENT '앱을 켤 때마다 새로 붙는 번호',
    host VARCHAR(255) NOT NULL COMMENT '앱이 도는 컴퓨터 이름',
    process_id BIGINT NOT NULL COMMENT '앱의 프로세스 번호',
    state VARCHAR(10) NOT NULL COMMENT 'USING 은 읽는 중 ENDING 은 ClickHouse 조회가 끝났는지 모름',
    sent_count INT NOT NULL COMMENT '끝을 모르게 된 때까지 보낸 조회 수',
    started_at DATETIME(6) NOT NULL COMMENT '표시를 남긴 시각',
    PRIMARY KEY (use_id),
    INDEX idx_statistics_result_use_result (result_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '수납 통계 결과를 읽는 중이라는 표시';

CREATE TABLE IF NOT EXISTS statistics_result_cleanup (
    result_no BIGINT UNSIGNED NOT NULL COMMENT '닫은 결과 번호',
    state VARCHAR(10) NOT NULL COMMENT 'CLOSED 는 닫음 DROPPED 는 표를 지움',
    daily_uuid CHAR(36) DEFAULT NULL COMMENT '청구 표의 고유 번호',
    transaction_uuid CHAR(36) DEFAULT NULL COMMENT '거래 표의 고유 번호',
    closed_at DATETIME(6) NOT NULL COMMENT '닫은 시각',
    dropped_at DATETIME(6) DEFAULT NULL COMMENT '표를 지운 시각',
    done_by VARCHAR(100) NOT NULL COMMENT '닫은 사람이나 작업',
    PRIMARY KEY (result_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '새 요청이 고를 수 없게 닫은 수납 통계 결과';

INSERT INTO statistics_cleanup_gate (basis, auto_enabled, changed_at)
SELECT 'billed-by-created-date.received-by-transaction-date.v1', 0, NOW(6)
WHERE NOT EXISTS (
    SELECT 1
    FROM statistics_cleanup_gate
    WHERE basis = 'billed-by-created-date.received-by-transaction-date.v1'
);

-- ---
-- add_medical_fee_treatment_type_unique: 한 진료에 같은 진료비 항목이 두 번 들어가지 않게 막는 색인을 더한다
-- 더한 날 2026년 12월 29일
-- 바꾸는 것은 색인 하나이고 저장된 진료비 기록은 바뀌지 않는다
-- 먼저 같은 진료에 같은 항목이 두 줄 이상 있는지 세어 보고 있으면 실행하지 않는다
-- 겹친 줄이 있으면 이 문장은 오류로 끝나고 아무것도 바뀌지 않는다
-- 색인이 이미 있으면 넘어간다
-- ---
SET @index_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'medical_fee'
      AND index_name = 'uk_medical_fee_treatment_type'
);

SET @add_index = IF(
    @index_exists = 0,
    'ALTER TABLE medical_fee ADD UNIQUE INDEX uk_medical_fee_treatment_type (treatment_id, medical_type_id)',
    'SELECT 1'
);

PREPARE add_index_statement FROM @add_index;
EXECUTE add_index_statement;
DEALLOCATE PREPARE add_index_statement;

-- ---
-- widen_contract_phone_columns: 계약처 전화번호 칸 둘을 암호로 바꾼 값이 들어가게 넓힌다
-- 더한 날 2026년 12월 29일
-- 바꾸는 것은 칸의 길이뿐이고 저장된 값은 바뀌지 않는다
-- 먼저 실행할 것은 없고 앱을 새로 배포하기 전에 실행한다
-- 칸이 이미 넓으면 넘어간다
-- ---
SET @short_column = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'contract'
      AND column_name = 'contract_telephone'
      AND character_maximum_length < 500
);

SET @widen_column = IF(
    @short_column = 1,
    'ALTER TABLE contract MODIFY COLUMN contract_telephone VARCHAR(500) NULL',
    'SELECT 1'
);

PREPARE widen_column_statement FROM @widen_column;
EXECUTE widen_column_statement;
DEALLOCATE PREPARE widen_column_statement;

SET @short_column = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'contract'
      AND column_name = 'contract_manager_tel'
      AND character_maximum_length < 500
);

SET @widen_column = IF(
    @short_column = 1,
    'ALTER TABLE contract MODIFY COLUMN contract_manager_tel VARCHAR(500) NULL',
    'SELECT 1'
);

PREPARE widen_column_statement FROM @widen_column;
EXECUTE widen_column_statement;
DEALLOCATE PREPARE widen_column_statement;

-- ---
-- create_staff_signature_table: 의사가 등록한 자기 서명의 이력을 담는 표를 만든다
-- 더한 날 2026년 12월 30일
-- 바꾸는 것은 새 표 하나이고 있던 표와 자료는 바뀌지 않는다
-- 먼저 직원 표가 있어야 한다
-- 표가 이미 있으면 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS staff_signature (
    signature_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '서명 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    user_id BIGINT NOT NULL COMMENT '서명 주인',
    version_no INT NOT NULL COMMENT '서명 판',
    method VARCHAR(10) NOT NULL COMMENT 'DRAW 는 직접 그림 UPLOAD 는 사진',
    object_key VARCHAR(300) NOT NULL COMMENT '저장소 안의 파일 위치',
    sha256 CHAR(64) NOT NULL COMMENT '서명 그림의 SHA-256 값',
    size_bytes INT NOT NULL COMMENT '서명 그림 크기',
    active_owner VARCHAR(40) DEFAULT NULL COMMENT '지금 쓰는 서명만 채우는 값',
    created_at DATETIME(6) NOT NULL COMMENT '등록한 시각',
    ended_at DATETIME(6) DEFAULT NULL COMMENT '바꾸거나 멈춘 시각',
    end_reason VARCHAR(10) DEFAULT NULL COMMENT 'CHANGED 는 변경 STOPPED 는 사용 중지',
    PRIMARY KEY (signature_id),
    UNIQUE INDEX uk_staff_signature_version (intt_cd, user_id, version_no),
    UNIQUE INDEX uk_staff_signature_active (active_owner),
    UNIQUE INDEX uk_staff_signature_object (object_key),
    INDEX idx_staff_signature_user (user_id),
    CONSTRAINT fk_staff_signature_user FOREIGN KEY (user_id) REFERENCES user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '직원 서명';

-- ---
-- create_account_suspension_table: 직원을 정지한 사유와 날짜와 처리한 사람을 담는 표를 만든다
-- 더한 날 2026년 12월 30일
-- 바꾸는 것은 새 표 하나이고 있던 표와 자료는 바뀌지 않는다
-- 먼저 직원 표가 있어야 한다
-- 전에 정지한 직원은 사유를 알 수 없어 채우지 않는다
-- 표가 이미 있으면 넘어간다
-- ---
CREATE TABLE IF NOT EXISTS account_suspension (
    suspension_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '정지 기록 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '정지한 기관 코드',
    user_id BIGINT NOT NULL COMMENT '정지된 직원',
    reason VARCHAR(20) NOT NULL COMMENT 'LEAVE 는 휴직 TRANSFER 는 타 병원 이직 WITHDRAWAL 은 본인 탈퇴 OTHER 는 기타',
    note VARCHAR(200) DEFAULT NULL COMMENT '참고 내용',
    scope VARCHAR(20) NOT NULL COMMENT 'ACCOUNT 는 계정 전체 INSTITUTION 은 이 병원만',
    was_primary BIT(1) NOT NULL COMMENT '정지 전에 대표 병원이었는지',
    employee_no VARCHAR(30) DEFAULT NULL COMMENT '정지할 때 쓰던 사원번호',
    active_owner VARCHAR(40) DEFAULT NULL COMMENT '정지 중인 기록만 채우는 값',
    suspended_at DATETIME(6) NOT NULL COMMENT '정지한 시각',
    suspended_by BIGINT NOT NULL COMMENT '정지를 처리한 사람',
    ended_at DATETIME(6) DEFAULT NULL COMMENT '정지가 끝난 시각',
    ended_by BIGINT DEFAULT NULL COMMENT '정지를 끝낸 사람',
    end_kind VARCHAR(20) DEFAULT NULL COMMENT 'RETURNED 는 복귀 RETIRED 는 퇴직',
    new_employee_no VARCHAR(30) DEFAULT NULL COMMENT '복귀하며 새로 받은 사원번호',
    PRIMARY KEY (suspension_id),
    UNIQUE INDEX uk_account_suspension_active (active_owner),
    INDEX idx_account_suspension_list (intt_cd, suspended_at),
    INDEX idx_account_suspension_user (user_id),
    CONSTRAINT fk_account_suspension_user FOREIGN KEY (user_id) REFERENCES user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '직원 정지 기록';

-- ---
-- add_user_license_number: 직원 표에 의사 면허번호 칸을 더한다
-- 더한 날짜 2026-12-30
-- 바꾸는 것은 비워 둘 수 있는 칸 하나뿐이고 있던 직원 자료는 그대로 둔다
-- 먼저 직원 표가 있어야 한다
-- 여러 번 실행해도 결과가 같다
-- ---
SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'user' AND column_name = 'license_number');
SET @statement := IF(@column_count = 0, 'ALTER TABLE user ADD COLUMN license_number VARCHAR(20) NULL COMMENT ''의사 면허번호''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- create_signed_document_tables: 서명한 의료 문서와 그 파일을 담는 표 둘을 만든다
-- 더한 날짜 2026-12-30
-- 바꾸는 것은 새 표 둘뿐이고 있던 표와 자료는 그대로 둔다
-- 먼저 직원 표와 직원 서명 표가 있어야 한다
-- 여러 번 실행해도 결과가 같다
-- ---
CREATE TABLE IF NOT EXISTS signed_document (
    signed_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '서명 문서 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    document_kind VARCHAR(20) NOT NULL COMMENT 'PRESCRIPTION 은 처방전 OPINION 은 의사소견서 CERTIFICATE 는 진단서',
    source_id BIGINT NOT NULL COMMENT '처방 번호나 소견서 번호나 진단서 번호',
    version_no INT NOT NULL COMMENT '문서 판',
    patient_no BIGINT NOT NULL COMMENT '환자 번호',
    status VARCHAR(12) NOT NULL COMMENT 'ISSUED 는 발급 SUPERSEDED 는 새 판으로 바뀜 CANCELLED 는 취소',
    active_source VARCHAR(60) DEFAULT NULL COMMENT '지금 유효한 문서만 채우는 값',
    content_sha256 CHAR(64) NOT NULL COMMENT '서명한 내용의 SHA-256 값',
    sign_method VARCHAR(12) NOT NULL COMMENT 'IMAGE 는 그림 서명이며 인증서 전자서명이 아님',
    signature_id BIGINT NOT NULL COMMENT '발급할 때 쓴 서명',
    signer_id BIGINT NOT NULL COMMENT '서명한 의사',
    signer_name VARCHAR(50) NOT NULL COMMENT '발급 당시 의사 이름',
    license_number VARCHAR(20) NOT NULL COMMENT '발급 당시 면허번호',
    institution_name VARCHAR(100) NOT NULL COMMENT '발급 당시 병원 이름',
    institution_address VARCHAR(200) DEFAULT NULL COMMENT '발급 당시 병원 주소',
    institution_tel VARCHAR(20) DEFAULT NULL COMMENT '발급 당시 병원 전화번호',
    signed_at DATETIME(6) NOT NULL COMMENT '서명한 시각',
    ended_at DATETIME(6) DEFAULT NULL COMMENT '취소하거나 새 판으로 바뀐 시각',
    ended_by BIGINT DEFAULT NULL COMMENT '취소하거나 새 판을 만든 사람',
    cancel_reason VARCHAR(200) DEFAULT NULL COMMENT '취소 사유',
    PRIMARY KEY (signed_id),
    UNIQUE INDEX uk_signed_document_version (intt_cd, document_kind, source_id, version_no),
    UNIQUE INDEX uk_signed_document_active (active_source),
    INDEX idx_signed_document_patient (patient_no),
    INDEX idx_signed_document_signature (signature_id),
    INDEX idx_signed_document_signer (signer_id),
    CONSTRAINT fk_signed_document_signature FOREIGN KEY (signature_id) REFERENCES staff_signature (signature_id),
    CONSTRAINT fk_signed_document_signer FOREIGN KEY (signer_id) REFERENCES user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '서명한 의료 문서';

CREATE TABLE IF NOT EXISTS signed_document_file (
    file_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '파일 번호',
    signed_id BIGINT NOT NULL COMMENT '서명 문서 번호',
    file_format VARCHAR(10) NOT NULL COMMENT 'PDF 는 발급 원본 DOCX 와 HWP 는 서명 없는 편집용 사본',
    object_key VARCHAR(300) NOT NULL COMMENT '저장소 안의 파일 위치',
    sha256 CHAR(64) NOT NULL COMMENT '파일의 SHA-256 값',
    size_bytes INT NOT NULL COMMENT '파일 크기',
    PRIMARY KEY (file_id),
    UNIQUE INDEX uk_signed_document_file_format (signed_id, file_format),
    UNIQUE INDEX uk_signed_document_file_object (object_key),
    CONSTRAINT fk_signed_document_file_document FOREIGN KEY (signed_id) REFERENCES signed_document (signed_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '서명한 의료 문서 파일';

-- ---
-- create_medical_opinion_table: 의사소견서를 담는 표를 만든다
-- 더한 날짜 2026-12-30
-- 바꾸는 것은 새 표 하나뿐이고 있던 표와 자료는 그대로 둔다
-- 먼저 진료 표와 직원 표가 있어야 한다
-- 여러 번 실행해도 결과가 같다
-- ---
CREATE TABLE IF NOT EXISTS medical_opinion (
    opinion_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '소견서 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    treatment_id BIGINT NOT NULL COMMENT '진료 번호',
    patient_no BIGINT NOT NULL COMMENT '환자 번호',
    doctor_id BIGINT NOT NULL COMMENT '작성한 의사',
    diagnosis VARCHAR(200) NOT NULL COMMENT '병명',
    content TEXT NOT NULL COMMENT '소견',
    diagnosis_kind VARCHAR(10) NOT NULL COMMENT 'CLINICAL 은 임상적 FINAL 은 최종',
    onset_date DATE DEFAULT NULL COMMENT '발병일',
    admission_from DATE DEFAULT NULL COMMENT '입원 시작일',
    admission_to DATE DEFAULT NULL COMMENT '입원 종료일',
    visit_from DATE DEFAULT NULL COMMENT '통원 시작일',
    visit_to DATE DEFAULT NULL COMMENT '통원 종료일',
    device_name VARCHAR(100) DEFAULT NULL COMMENT '보조기명',
    device_from DATE DEFAULT NULL COMMENT '보조기 사용 시작일',
    device_to DATE DEFAULT NULL COMMENT '보조기 사용 종료일',
    submit_to VARCHAR(100) DEFAULT NULL COMMENT '제출처',
    note TEXT DEFAULT NULL COMMENT '참고사항',
    revision_no INT NOT NULL COMMENT '고칠 때마다 하나씩 느는 번호',
    created_at DATETIME(6) NOT NULL COMMENT '작성한 시각',
    updated_at DATETIME(6) NOT NULL COMMENT '마지막으로 고친 시각',
    PRIMARY KEY (opinion_id),
    INDEX idx_medical_opinion_treatment (treatment_id),
    INDEX idx_medical_opinion_patient (patient_no),
    INDEX idx_medical_opinion_doctor (doctor_id),
    CONSTRAINT fk_medical_opinion_treatment FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id),
    CONSTRAINT fk_medical_opinion_doctor FOREIGN KEY (doctor_id) REFERENCES user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의사소견서';

-- ---
-- create_medical_professional_tables: 의료인과 면허와 로그인 계정의 연결을 담는 표 셋을 만들고 직원 표의 면허번호를 옮긴다
-- 더한 날짜 2026-12-30
-- 바꾸는 것은 새 표 셋뿐이다 직원 표의 면허번호 칸은 되돌릴 때를 위해 지우지 않으며 이제 앱이 읽지 않는다
-- 먼저 직원 표에 면허번호 칸이 있어야 한다
-- 같은 면허번호를 쓰는 직원이 둘 이상이거나 어느 병원 직원인지 모르면 새 표를 만들기 전에 멈춘다 그때는 사람이 먼저 확인한다
-- 옮긴 면허는 확인 전이고 연결은 요청 상태라 본인 확인과 관리자 승인 뒤에 서명할 수 있다
-- 여러 번 실행해도 결과가 같다
-- ---
-- 1. 같은 면허번호가 있으면 없는 표를 읽게 해서 멈춘다
SET @duplicate_count := (SELECT COUNT(*) FROM (SELECT TRIM(license_number) AS number FROM user
    WHERE TRIM(license_number) <> '' GROUP BY TRIM(license_number) HAVING COUNT(*) > 1) duplicated);
SET @statement := IF(@duplicate_count > 0, 'SELECT 1 FROM duplicate_license_number_needs_check', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- 2. 병원을 모르는 직원에게 면허번호가 있으면 멈춘다
SET @homeless_count := (SELECT COUNT(*) FROM user u WHERE TRIM(u.license_number) <> '' AND COALESCE(u.intt_cd,
    (SELECT MIN(i.institution_code) FROM user_institution ui JOIN institution i ON i.institution_id = ui.institution_id
     WHERE ui.user_id = u.id)) IS NULL);
SET @statement := IF(@homeless_count > 0, 'SELECT 1 FROM license_holder_without_institution', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- 3. 새 표를 만든다
CREATE TABLE IF NOT EXISTS medical_professional (
    professional_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '의료인 번호이고 로그인 계정이 바뀌어도 그대로다',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    created_by BIGINT DEFAULT NULL COMMENT '만든 사람이고 옮겨 온 자료는 비어 있다',
    PRIMARY KEY (professional_id),
    CONSTRAINT fk_medical_professional_creator FOREIGN KEY (created_by) REFERENCES user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의료인';

CREATE TABLE IF NOT EXISTS medical_license (
    license_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '면허 기록 번호',
    professional_id BIGINT NOT NULL COMMENT '면허 주인인 의료인',
    license_kind VARCHAR(20) NOT NULL COMMENT 'DOCTOR 는 의사 DENTIST 는 치과의사 KOREAN_MEDICINE 은 한의사',
    license_number VARCHAR(20) NOT NULL COMMENT '면허번호',
    license_status VARCHAR(12) NOT NULL COMMENT 'VALID 는 유효 SUSPENDED 는 자격정지 REVOKED 는 취소이고 퇴사와 관계없다',
    issued_on DATE DEFAULT NULL COMMENT '면허 발급일',
    verified_at DATETIME(6) DEFAULT NULL COMMENT '관리자가 면허증을 보고 확인한 시각',
    verified_by BIGINT DEFAULT NULL COMMENT '확인한 관리자',
    created_at DATETIME(6) NOT NULL COMMENT '등록한 시각',
    updated_at DATETIME(6) NOT NULL COMMENT '마지막으로 바뀐 시각',
    PRIMARY KEY (license_id),
    UNIQUE INDEX uk_medical_license_number (license_kind, license_number),
    UNIQUE INDEX uk_medical_license_professional (professional_id, license_kind),
    CONSTRAINT fk_medical_license_professional FOREIGN KEY (professional_id) REFERENCES medical_professional (professional_id),
    CONSTRAINT fk_medical_license_verifier FOREIGN KEY (verified_by) REFERENCES user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의료인의 면허';

CREATE TABLE IF NOT EXISTS professional_account (
    link_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '연결 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '연결을 요청한 기관 코드',
    professional_id BIGINT NOT NULL COMMENT '의료인 번호',
    user_id BIGINT NOT NULL COMMENT '로그인 계정',
    link_status VARCHAR(12) NOT NULL COMMENT 'REQUESTED 는 요청 APPROVED 는 승인 REJECTED 는 거절 ENDED 는 끝남',
    active_user BIGINT DEFAULT NULL COMMENT '요청 중이거나 승인된 연결만 채우는 계정 번호',
    requested_by BIGINT DEFAULT NULL COMMENT '요청한 사람이고 옮겨 온 자료는 비어 있다',
    requested_at DATETIME(6) NOT NULL COMMENT '요청한 시각',
    self_confirmed_at DATETIME(6) DEFAULT NULL COMMENT '본인이 비밀번호로 확인한 시각',
    decided_by BIGINT DEFAULT NULL COMMENT '승인하거나 거절하거나 끝낸 사람',
    decided_at DATETIME(6) DEFAULT NULL COMMENT '승인하거나 거절하거나 끝낸 시각',
    decide_reason VARCHAR(200) DEFAULT NULL COMMENT '거절하거나 끝낸 사유',
    PRIMARY KEY (link_id),
    UNIQUE INDEX uk_professional_account_active (active_user),
    INDEX idx_professional_account_professional (professional_id),
    INDEX idx_professional_account_user (user_id),
    INDEX idx_professional_account_list (link_status, link_id),
    CONSTRAINT fk_professional_account_professional FOREIGN KEY (professional_id) REFERENCES medical_professional (professional_id),
    CONSTRAINT fk_professional_account_user FOREIGN KEY (user_id) REFERENCES user (id),
    CONSTRAINT chk_professional_account_active CHECK (((link_status IN ('REQUESTED', 'APPROVED')) = (active_user IS NOT NULL))),
    CONSTRAINT chk_professional_account_approved CHECK (((link_status <> 'APPROVED') OR ((self_confirmed_at IS NOT NULL) AND (decided_by IS NOT NULL) AND (decided_at IS NOT NULL))))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의료인과 로그인 계정의 연결';

-- 4. 아직 옮기지 않은 면허번호마다 의료인을 하나씩 만든다
-- 넣는 문장 셋은 함께 확정된다 도중에 오류가 나면 ROLLBACK 을 먼저 실행한 뒤 원인을 고친다
START TRANSACTION;
SET @professional_base := (SELECT COALESCE(MAX(professional_id), 0) FROM medical_professional);
INSERT INTO medical_professional (professional_id, created_at)
SELECT @professional_base + u.id, NOW(6) FROM user u
WHERE TRIM(u.license_number) <> ''
  AND NOT EXISTS (SELECT 1 FROM medical_license l WHERE l.license_kind = 'DOCTOR' AND l.license_number = CONVERT(TRIM(u.license_number) USING utf8mb4) COLLATE utf8mb4_unicode_ci)
  AND NOT EXISTS (SELECT 1 FROM professional_account a WHERE a.user_id = u.id);

-- 5. 면허를 확인 전으로 옮긴다
INSERT INTO medical_license (professional_id, license_kind, license_number, license_status, created_at, updated_at)
SELECT p.professional_id, 'DOCTOR', TRIM(u.license_number), 'VALID', NOW(6), NOW(6)
FROM user u JOIN medical_professional p ON p.professional_id = @professional_base + u.id
WHERE TRIM(u.license_number) <> ''
  AND NOT EXISTS (SELECT 1 FROM medical_license l WHERE l.license_kind = 'DOCTOR' AND l.license_number = CONVERT(TRIM(u.license_number) USING utf8mb4) COLLATE utf8mb4_unicode_ci);

-- 6. 연결을 요청 상태로 옮긴다
INSERT INTO professional_account (intt_cd, professional_id, user_id, link_status, active_user, requested_at)
SELECT COALESCE(u.intt_cd, (SELECT MIN(i.institution_code) FROM user_institution ui
    JOIN institution i ON i.institution_id = ui.institution_id WHERE ui.user_id = u.id)),
    l.professional_id, u.id, 'REQUESTED', u.id, NOW(6)
FROM user u JOIN medical_license l ON l.license_kind = 'DOCTOR' AND l.license_number = CONVERT(TRIM(u.license_number) USING utf8mb4) COLLATE utf8mb4_unicode_ci
WHERE NOT EXISTS (SELECT 1 FROM professional_account a WHERE a.user_id = u.id);
COMMIT;

-- ---
-- extend_medical_documents: 진료확인서와 세부산정내역서와 검사결과지를 발급할 칸과 표를 더한다
-- ---
-- 더한 날짜 2026-12-30
-- 먼저 create_signed_document_tables 구획이 끝나 있어야 한다
-- 새 칸은 비어 있어도 되므로 기존 자료의 값은 바뀌지 않는다
-- 이미 발급한 문서의 발급자는 서명한 의사로 채운다
-- 여러 번 실행해도 결과가 같다
-- ---
-- 1. 진료확인서 발급 대상을 담는 표를 만든다
CREATE TABLE IF NOT EXISTS visit_confirmation (
    confirmation_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '진료확인서 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    patient_no BIGINT NOT NULL COMMENT '환자 번호',
    doctor_id BIGINT NOT NULL COMMENT '확인하는 담당 의사',
    visit_from DATE NOT NULL COMMENT '확인할 진료의 시작일',
    visit_to DATE NOT NULL COMMENT '확인할 진료의 종료일',
    purpose VARCHAR(100) DEFAULT NULL COMMENT '용도',
    created_by BIGINT NOT NULL COMMENT '작성자',
    created_at DATETIME(6) NOT NULL COMMENT '작성 시각',
    updated_at DATETIME(6) NOT NULL COMMENT '마지막으로 바뀐 시각',
    revision INT NOT NULL COMMENT '수정 번호',
    PRIMARY KEY (confirmation_id),
    INDEX idx_visit_confirmation_patient (intt_cd, patient_no),
    CONSTRAINT fk_visit_confirmation_doctor FOREIGN KEY (doctor_id) REFERENCES user (id),
    CONSTRAINT fk_visit_confirmation_creator FOREIGN KEY (created_by) REFERENCES user (id),
    CONSTRAINT chk_visit_confirmation_period CHECK ((visit_from <= visit_to))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '진료확인서 발급 대상';

-- 2. 새 칸 열한 개를 더한다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'medical_type' AND column_name = 'coverage_kind') = 0,
    'ALTER TABLE medical_type ADD COLUMN coverage_kind VARCHAR(20) DEFAULT NULL COMMENT ''COVERED 는 급여 FULL_SELF_PAY 는 전액본인부담 NON_COVERED 는 비급여이고 비어 있으면 모름''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'medical_fee' AND column_name = 'coverage_kind') = 0,
    'ALTER TABLE medical_fee ADD COLUMN coverage_kind VARCHAR(20) DEFAULT NULL COMMENT ''진료비를 넣을 때의 급여 구분''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'examination' AND column_name = 'examination_code') = 0,
    'ALTER TABLE examination ADD COLUMN examination_code VARCHAR(30) DEFAULT NULL COMMENT ''검사코드''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'examination' AND column_name = 'result_unit') = 0,
    'ALTER TABLE examination ADD COLUMN result_unit VARCHAR(30) DEFAULT NULL COMMENT ''결과 단위''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'examination' AND column_name = 'reference_range') = 0,
    'ALTER TABLE examination ADD COLUMN reference_range VARCHAR(100) DEFAULT NULL COMMENT ''참고치''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'result_unit') = 0,
    'ALTER TABLE examination_result ADD COLUMN result_unit VARCHAR(30) DEFAULT NULL COMMENT ''확정할 때의 결과 단위''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'reference_range') = 0,
    'ALTER TABLE examination_result ADD COLUMN reference_range VARCHAR(100) DEFAULT NULL COMMENT ''확정할 때의 참고치''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'confirmed_at') = 0,
    'ALTER TABLE examination_result ADD COLUMN confirmed_at DATETIME(6) DEFAULT NULL COMMENT ''결과를 확정한 시각''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'confirmed_by') = 0,
    'ALTER TABLE examination_result ADD COLUMN confirmed_by BIGINT DEFAULT NULL COMMENT ''결과를 확정한 의사''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'signed_document' AND column_name = 'issued_by') = 0,
    'ALTER TABLE signed_document ADD COLUMN issued_by BIGINT DEFAULT NULL COMMENT ''발급한 사람''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'signed_document' AND column_name = 'issuer_name') = 0,
    'ALTER TABLE signed_document ADD COLUMN issuer_name VARCHAR(50) DEFAULT NULL COMMENT ''발급 당시 발급한 사람 이름''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- 3. 이미 발급한 문서의 발급자를 서명한 의사로 채운 뒤 반드시 있어야 하는 칸으로 바꾼다
UPDATE signed_document SET issued_by = signer_id, issuer_name = signer_name WHERE issued_by IS NULL AND signer_id IS NOT NULL;
ALTER TABLE signed_document MODIFY issued_by BIGINT NOT NULL COMMENT '발급한 사람';
ALTER TABLE signed_document MODIFY issuer_name VARCHAR(50) NOT NULL COMMENT '발급 당시 발급한 사람 이름';

-- 4. 서명이 없는 문서를 위해 서명 칸 넷을 비울 수 있게 한다
ALTER TABLE signed_document MODIFY signature_id BIGINT DEFAULT NULL COMMENT '발급할 때 쓴 서명이고 서명 없는 문서는 비어 있다';
ALTER TABLE signed_document MODIFY signer_id BIGINT DEFAULT NULL COMMENT '서명한 의사이고 서명 없는 문서는 비어 있다';
ALTER TABLE signed_document MODIFY signer_name VARCHAR(50) DEFAULT NULL COMMENT '발급 당시 의사 이름이고 서명 없는 문서는 비어 있다';
ALTER TABLE signed_document MODIFY license_number VARCHAR(20) DEFAULT NULL COMMENT '발급 당시 면허번호이고 서명 없는 문서는 비어 있다';

ALTER TABLE signed_document MODIFY document_kind VARCHAR(20) NOT NULL COMMENT 'PRESCRIPTION 은 처방전 OPINION 은 의사소견서 CERTIFICATE 는 진단서 VISIT_CONFIRMATION 은 진료확인서 FEE_DETAIL 은 세부산정내역서 EXAM_RESULT 는 검사결과지';
ALTER TABLE signed_document MODIFY source_id BIGINT NOT NULL COMMENT '문서의 원본 번호이고 검사결과지는 진료 번호 세부산정내역서는 수납 번호';
ALTER TABLE signed_document MODIFY sign_method VARCHAR(12) NOT NULL COMMENT 'IMAGE 는 그림 서명이며 인증서 전자서명이 아님 NONE 은 서명이 없는 문서';
ALTER TABLE signed_document MODIFY signed_at DATETIME(6) NOT NULL COMMENT '발급한 시각';

-- 5. 서명 정보가 일부만 들어가는 일과 확정 정보가 반만 들어가는 일을 막는다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'fk_signed_document_issuer') = 0,
    'ALTER TABLE signed_document ADD CONSTRAINT fk_signed_document_issuer FOREIGN KEY (issued_by) REFERENCES user (id)', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'fk_examination_result_confirmer') = 0,
    'ALTER TABLE examination_result ADD CONSTRAINT fk_examination_result_confirmer FOREIGN KEY (confirmed_by) REFERENCES user (id)', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_signed_document_signature') = 0,
    'ALTER TABLE signed_document ADD CONSTRAINT chk_signed_document_signature CHECK (((document_kind = ''FEE_DETAIL'') AND (sign_method = ''NONE'') AND (signature_id IS NULL) AND (signer_id IS NULL) AND (signer_name IS NULL) AND (license_number IS NULL)) OR ((document_kind <> ''FEE_DETAIL'') AND (sign_method = ''IMAGE'') AND (signature_id IS NOT NULL) AND (signer_id IS NOT NULL) AND (signer_name IS NOT NULL) AND (license_number IS NOT NULL)))', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF((SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_examination_result_confirm') = 0,
    'ALTER TABLE examination_result ADD CONSTRAINT chk_examination_result_confirm CHECK (((confirmed_at IS NULL) = (confirmed_by IS NULL)))', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- split_holiday_by_institution: 공휴일은 모든 병원이 함께 쓰고 병원 휴진은 병원마다 따로 둔다
-- ---
-- 더한 날짜 2026-12-30
-- 먼저 up3 이 끝나 있어야 한다
-- 공휴일의 병원 코드를 비우고 날짜 하나에 하나이던 제한을 병원마다 하루에 하나로 바꾼다
-- 행은 지우지 않으며 여러 번 실행해도 결과가 같다
-- ---
-- 1. 새 제한을 먼저 만든다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'holiday' AND index_name = 'uk_holiday_owner') = 0,
    'CREATE UNIQUE INDEX uk_holiday_owner ON holiday (holiday_date, (COALESCE(intt_cd, '''')))', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- 2. 공휴일의 병원 코드를 비운다
UPDATE holiday SET intt_cd = NULL WHERE holiday_national = 1 AND intt_cd IS NOT NULL;

-- 3. 날짜만 보던 옛 제한을 없앤다 이름이 다른 것이 둘 있을 수 있어 두 번 확인한다
SET @old_index = (SELECT MIN(index_name) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'holiday'
    AND non_unique = 0 AND column_name = 'holiday_date' AND index_name <> 'uk_holiday_owner');
SET @statement := IF(@old_index IS NULL, 'SELECT 1', CONCAT('ALTER TABLE holiday DROP INDEX `', @old_index, '`'));
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @old_index = (SELECT MIN(index_name) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'holiday'
    AND non_unique = 0 AND column_name = 'holiday_date' AND index_name <> 'uk_holiday_owner');
SET @statement := IF(@old_index IS NULL, 'SELECT 1', CONCAT('ALTER TABLE holiday DROP INDEX `', @old_index, '`'));
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- 4. 어느 병원 것인지 모르는 휴진의 건수를 보여 준다 0 이 아니면 병원을 확인해 직접 채운다
SELECT COUNT(*) AS closure_without_institution FROM holiday WHERE holiday_national = 0 AND intt_cd IS NULL;

-- ---
-- widen_contract_manager_email: 계약처 담당자 이메일 칸을 암호로 바꾼 값이 들어가게 넓힌다
-- ---
-- 더한 날짜 2026-12-30
-- 먼저 실행할 것은 없고 앱을 새로 배포하기 전에 실행한다
-- 바꾸는 것은 칸의 길이뿐이고 저장된 값은 바뀌지 않는다
-- 칸이 이미 넓으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'contract'
    AND column_name = 'contract_manager_email' AND character_maximum_length < 500) = 1,
    'ALTER TABLE contract MODIFY COLUMN contract_manager_email VARCHAR(500) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- create_institution_department: 병원마다 쓰는 부서를 저장하는 표를 만든다
-- ---
-- 더한 날짜 2026-12-31
-- 먼저 up3 이 끝나 있어야 하고 앱을 새로 배포하기 전에 실행한다
-- 병원과 부서와 직원 표는 바꾸지 않는다
-- 지금 직원이 일하는 부서를 그 병원이 쓰는 부서로 넣는다 퇴직한 직원은 세지 않는다
-- 표가 비어 있을 때 처음 한 번만 넣는다
-- 한 줄이라도 있으면 아무것도 넣거나 바꾸지 않아 관리자가 정한 부서가 그대로 남으므로 여러 번 실행할 수 있다
CREATE TABLE IF NOT EXISTS institution_department (
    institution_department_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    is_active BIT(1) NOT NULL COMMENT '지금 쓰는지',
    institution_id BIGINT NOT NULL,
    department_id BIGINT NOT NULL,
    PRIMARY KEY (institution_department_id),
    UNIQUE KEY uk_institution_department (institution_id, department_id),
    KEY idx_institution_department_department (department_id),
    CONSTRAINT fk_institution_department_institution FOREIGN KEY (institution_id) REFERENCES institution (institution_id),
    CONSTRAINT fk_institution_department_department FOREIGN KEY (department_id) REFERENCES department (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

INSERT INTO institution_department (institution_id, department_id, is_active, intt_cd, created_date, last_modified_date)
SELECT worked.institution_id, worked.department_id, 1, worked.institution_code, NOW(6), NOW(6)
FROM (SELECT DISTINCT i.institution_id, i.institution_code, u.department_id
      FROM user_institution ui
      JOIN institution i ON i.institution_id = ui.institution_id
      JOIN user u ON u.id = ui.user_id
      WHERE u.department_id IS NOT NULL AND u.account_status <> 'RETIRED') worked
WHERE NOT EXISTS (SELECT 1 FROM institution_department);
