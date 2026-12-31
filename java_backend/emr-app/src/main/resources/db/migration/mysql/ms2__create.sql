-- =============================================================================
-- create: 표 만들기
-- -----
-- 목적
-- - 모든 표를 한 파일에 모은다
-- 대상
-- - MySQL
-- 주의
-- - 새 데이터베이스는 setting create column comment insert select 순서로 실행한다
-- - 이미 반영된 데이터베이스에는 이 묶음을 다시 실행하지 않는다
-- - 구조가 바뀌면 번호를 붙인 새 파일을 만들지 않고 이 묶음 안에서 고친다
-- - 색인과 외래 키는 column 파일에 있다
-- =============================================================================

-- 공통 기록과 인증
-- ---
-- audit_log: 환자 조회와 변경을 남기는 기록
-- ---
CREATE TABLE audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    action_type VARCHAR(50) NOT NULL,
    after_data TEXT,
    before_data TEXT,
    created_at DATETIME(6) NOT NULL,
    entity_id VARCHAR(100) NOT NULL,
    entity_type VARCHAR(100) NOT NULL,
    ip_address VARCHAR(45) DEFAULT NULL,
    outcome VARCHAR(20) DEFAULT NULL,
    reason VARCHAR(200) DEFAULT NULL COMMENT '조회 사유 선택 입력',
    user_agent VARCHAR(500) DEFAULT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- token_revocation: 토큰 폐기 기록
-- ---
CREATE TABLE token_revocation (
    revocation_key VARCHAR(40) NOT NULL COMMENT 'S 로 시작하면 로그인 번호 U 로 시작하면 직원 번호',
    user_id BIGINT NOT NULL COMMENT '직원 번호',
    revoked_at_ms BIGINT NOT NULL COMMENT '폐기한 시각 1970년부터 센 밀리초',
    expires_at_ms BIGINT NOT NULL COMMENT '이 줄을 지워도 되는 시각 1970년부터 센 밀리초',
    PRIMARY KEY (revocation_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '토큰 폐기 기록';

-- ---
-- encryption_key_check: 암호화 키 확인
-- ---
CREATE TABLE encryption_key_check (
    check_name VARCHAR(50) NOT NULL COMMENT '확인 이름',
    encrypted_label VARCHAR(500) NOT NULL COMMENT '고정 문구를 암호화한 값',
    label_hmac VARCHAR(64) NOT NULL COMMENT '고정 문구의 블라인드 인덱스 값',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    PRIMARY KEY (check_name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '암호화 키 확인';

-- ---
-- notification: 업무 알림
-- ---
CREATE TABLE notification (
    notification_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '알림 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    recipient_user_id BIGINT NOT NULL COMMENT '받는 직원 번호',
    notification_type VARCHAR(40) NOT NULL COMMENT '알림 종류',
    title VARCHAR(200) NOT NULL COMMENT '제목',
    body VARCHAR(500) DEFAULT NULL COMMENT '내용',
    ref_type VARCHAR(40) DEFAULT NULL COMMENT '관련 업무 종류',
    ref_id VARCHAR(40) DEFAULT NULL COMMENT '관련 업무 번호',
    dedupe_key VARCHAR(100) NOT NULL COMMENT '중복 방지 키',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    read_at DATETIME(6) DEFAULT NULL COMMENT '읽은 시각',
    PRIMARY KEY (notification_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '업무 알림';

-- ---
-- unhandled_notification: 받을 직원이 없거나 보내지 못한 업무 알림
-- ---
CREATE TABLE unhandled_notification (
    unhandled_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    reason VARCHAR(20) NOT NULL,
    title VARCHAR(200) NOT NULL,
    ref_type VARCHAR(40) NOT NULL,
    ref_id VARCHAR(40) NOT NULL,
    dedupe_key VARCHAR(100) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    resolved_at DATETIME(6) DEFAULT NULL,
    resolved_by BIGINT DEFAULT NULL,
    PRIMARY KEY (unhandled_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 병원과 직원
-- ---
-- institution: 병원
-- ---
CREATE TABLE institution (
    institution_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    director_name VARCHAR(50) DEFAULT NULL,
    institution_address VARCHAR(200) DEFAULT NULL,
    institution_code VARCHAR(10) NOT NULL,
    institution_email VARCHAR(100) DEFAULT NULL,
    institution_eng_name VARCHAR(100) DEFAULT NULL,
    institution_name VARCHAR(100) NOT NULL,
    institution_tel VARCHAR(20) DEFAULT NULL,
    is_active BIT(1) NOT NULL,
    PRIMARY KEY (institution_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- department: 진료과와 부서
-- ---
CREATE TABLE department (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    department_code VARCHAR(10) NOT NULL,
    department_eng_name VARCHAR(100) DEFAULT NULL,
    department_name VARCHAR(100) NOT NULL,
    department_type ENUM('ADMINISTRATIVE','CENTER','CLINICAL','IT','OTHER','SUPPORT','WARD') NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- user: 직원 계정
-- ---
CREATE TABLE user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    account_status ENUM('ACTIVE','RETIRED','SUSPENDED','WAITING_APPROVAL') DEFAULT NULL,
    address VARCHAR(200) DEFAULT NULL,
    birth DATETIME(6) DEFAULT NULL,
    email VARCHAR(500) DEFAULT NULL,
    employee_no VARCHAR(30) DEFAULT NULL,
    gender ENUM('FEMALE','MALE','OTHER') DEFAULT NULL,
    hire_date DATETIME(6) DEFAULT NULL,
    login_id VARCHAR(50) NOT NULL,
    name VARCHAR(50) NOT NULL,
    password VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL,
    tel_num VARCHAR(500) DEFAULT NULL,
    department_id BIGINT DEFAULT NULL,
    license_number VARCHAR(20) DEFAULT NULL COMMENT '의사 면허번호',
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- user_institution: 직원이 속한 병원
-- ---
CREATE TABLE user_institution (
    user_institution_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    is_primary BIT(1) NOT NULL,
    institution_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (user_institution_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- institution_department: 병원마다 쓰는 부서
-- ---
CREATE TABLE institution_department (
    institution_department_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    is_active BIT(1) NOT NULL COMMENT '지금 쓰는지',
    institution_id BIGINT NOT NULL,
    department_id BIGINT NOT NULL,
    PRIMARY KEY (institution_department_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- employment_history: 직원 재직 이력
-- ---
CREATE TABLE employment_history (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(20) NOT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    employee_no VARCHAR(30) NOT NULL,
    employment_status ENUM('ACTIVE','RETIRED','SUSPENDED','WAITING_APPROVAL') NOT NULL,
    hire_date DATETIME(6) DEFAULT NULL,
    memo VARCHAR(255) DEFAULT NULL,
    retire_date DATETIME(6) DEFAULT NULL,
    role VARCHAR(20) NOT NULL,
    tenure_sequence INT NOT NULL,
    department_id BIGINT DEFAULT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- account_suspension: 직원 정지 기록
-- ---
CREATE TABLE account_suspension (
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
    PRIMARY KEY (suspension_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '직원 정지 기록';

-- ---
-- user_activity_log: 직원 활동 기록
-- ---
CREATE TABLE user_activity_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    activity_time DATETIME(6) NOT NULL,
    activity_type VARCHAR(255) NOT NULL,
    description VARCHAR(255) DEFAULT NULL,
    ip_address VARCHAR(45) DEFAULT NULL,
    user_agent VARCHAR(500) DEFAULT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 환자
-- ---
-- patient: 환자
-- ---
CREATE TABLE patient (
    patient_no BIGINT NOT NULL,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    email_hmac VARCHAR(64) DEFAULT NULL,
    guardian VARCHAR(50) DEFAULT NULL,
    patient_hypass_yn BIT(1) DEFAULT NULL,
    patient_foreign BIT(1) NOT NULL,
    passport_hmac VARCHAR(64) DEFAULT NULL,
    patient_address VARCHAR(200) DEFAULT NULL,
    patient_birth DATE DEFAULT NULL,
    patient_email VARCHAR(500) NOT NULL,
    patient_gender VARCHAR(10) NOT NULL,
    patient_last_visit DATE DEFAULT NULL,
    patient_name VARCHAR(50) NOT NULL,
    patient_passport VARCHAR(500) DEFAULT NULL,
    patient_rrn VARCHAR(500) NOT NULL,
    patient_tel VARCHAR(500) NOT NULL,
    rrn_hmac VARCHAR(64) DEFAULT NULL,
    tel_hmac VARCHAR(64) DEFAULT NULL,
    passport_enc_version TINYINT DEFAULT NULL COMMENT '여권번호 암호화 형식 비어 있으면 평문 1이면 현재 형식',
    PRIMARY KEY (patient_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- patient_number_counter: 환자 번호 발급 카운터
-- ---
CREATE TABLE patient_number_counter (
    counter_name VARCHAR(40) NOT NULL COMMENT '카운터 이름',
    current_value BIGINT NOT NULL COMMENT '마지막으로 발급한 환자 번호',
    updated_at DATETIME(6) NOT NULL COMMENT '마지막으로 값을 바꾼 시각',
    PRIMARY KEY (counter_name),
    CONSTRAINT chk_patient_number_counter_range CHECK ((current_value BETWEEN 0 AND 99999999))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '환자 번호 발급 카운터';

-- 접수와 예약과 진료
-- ---
-- reservation: 예약
-- ---
CREATE TABLE reservation (
    reservation_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    reservation_change_cause VARCHAR(500) DEFAULT NULL,
    reservation_change_datetime DATETIME(6) DEFAULT NULL,
    reservation_datetime DATETIME(6) NOT NULL,
    reservation_status ENUM('CANCELLED','COMPLETED','CONFIRMED','PENDING') NOT NULL,
    reservation_yn VARCHAR(1) DEFAULT NULL,
    patient_no BIGINT NOT NULL,
    user_id BIGINT DEFAULT NULL,
    PRIMARY KEY (reservation_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- check_in: 접수
-- ---
CREATE TABLE check_in (
    check_in_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    check_in_comment VARCHAR(500) DEFAULT NULL,
    check_in_date DATETIME(6) NOT NULL,
    check_in_status ENUM('CANCELLED','COMPLETED','PENDING') NOT NULL,
    checkin_day DATE DEFAULT NULL,
    dup_slot INT DEFAULT NULL,
    department_id BIGINT DEFAULT NULL,
    patient_no BIGINT NOT NULL,
    user_id BIGINT DEFAULT NULL,
    reservation_id BIGINT DEFAULT NULL COMMENT '예약 번호 예약 없이 온 접수는 비워 둔다',
    PRIMARY KEY (check_in_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- treatments: 진료
-- ---
CREATE TABLE treatments (
    treatment_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    treatment_comment TEXT,
    treatment_date DATETIME(6) NOT NULL,
    treatment_dept VARCHAR(100) DEFAULT NULL,
    treatment_end_time DATETIME(6) DEFAULT NULL,
    treatment_start_time DATETIME(6) DEFAULT NULL,
    treatment_status ENUM('CANCELLED','COMPLETED','IN_PROGRESS','PENDING') NOT NULL,
    treatment_type ENUM('EMERGENCY','INPATIENT','OUTPATIENT') NOT NULL,
    check_in_id BIGINT DEFAULT NULL,
    department_id BIGINT DEFAULT NULL,
    patient_no BIGINT DEFAULT NULL,
    treatment_doc BIGINT NOT NULL,
    called_at DATETIME(6) DEFAULT NULL COMMENT '환자 호출 시각',
    PRIMARY KEY (treatment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- out_treatments: 외래 진료
-- ---
CREATE TABLE out_treatments (
    treatment_id BIGINT NOT NULL,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    treatment_comment TEXT,
    treatment_status ENUM('CANCELLED','COMPLETED','IN_PROGRESS','PENDING') DEFAULT NULL,
    check_in_id BIGINT NOT NULL,
    pre_treatment_id BIGINT DEFAULT NULL,
    PRIMARY KEY (treatment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- in_treatments: 입원 진료
-- ---
CREATE TABLE in_treatments (
    treatment_id BIGINT NOT NULL,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    treatment_status ENUM('CANCELLED','COMPLETED','IN_PROGRESS','PENDING') DEFAULT NULL,
    check_in_id BIGINT NOT NULL,
    PRIMARY KEY (treatment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- emergency_treatments: 응급 진료
-- ---
CREATE TABLE emergency_treatments (
    treatment_id BIGINT NOT NULL,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    treatment_status ENUM('CANCELLED','COMPLETED','IN_PROGRESS','PENDING') DEFAULT NULL,
    check_in_id BIGINT NOT NULL,
    PRIMARY KEY (treatment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- doctor_treatment: 의사 진료 시간
-- ---
CREATE TABLE doctor_treatment (
    doctor_treatment_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    doctor_treatment_endtime DATETIME(6) DEFAULT NULL,
    doctor_treatment_starttime DATETIME(6) NOT NULL,
    patient_no BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (doctor_treatment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- prescription: 처방
-- ---
CREATE TABLE prescription (
    prescription_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    prescription_date DATETIME(6) NOT NULL,
    prescription_memo TEXT,
    prescription_status ENUM('CANCELLED','DISPENSED','PENDING','PRESCRIBED') NOT NULL,
    prescription_type ENUM('EMERGENCY','INPATIENT','OUTPATIENT') NOT NULL,
    patient_no BIGINT NOT NULL,
    prescription_doc BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    PRIMARY KEY (prescription_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- prescription_item: 처방 약품
-- ---
CREATE TABLE prescription_item (
    prescription_item_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    days INT NOT NULL,
    dosage VARCHAR(500) NOT NULL,
    dose VARCHAR(100) NOT NULL,
    drug_code VARCHAR(50) NOT NULL,
    drug_name VARCHAR(200) NOT NULL,
    frequency INT NOT NULL,
    special_note TEXT,
    total_quantity INT NOT NULL,
    unit VARCHAR(20) NOT NULL,
    prescription_id BIGINT NOT NULL,
    PRIMARY KEY (prescription_item_id),
    CONSTRAINT prescription_item_chk_1 CHECK (((days <= 365) AND (days >= 1))),
    CONSTRAINT prescription_item_chk_2 CHECK (((frequency <= 10) AND (frequency >= 1))),
    CONSTRAINT prescription_item_chk_3 CHECK ((total_quantity >= 1))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- medical_type: 진료 구분
-- ---
CREATE TABLE medical_type (
    medical_type_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    is_active BIT(1) NOT NULL,
    medical_type_code VARCHAR(50) NOT NULL,
    medical_type_description TEXT,
    medical_type_fee BIGINT NOT NULL,
    medical_type_name VARCHAR(255) NOT NULL,
    coverage_kind VARCHAR(20) DEFAULT NULL COMMENT 'COVERED 는 급여 FULL_SELF_PAY 는 전액본인부담 NON_COVERED 는 비급여이고 비어 있으면 모름',
    PRIMARY KEY (medical_type_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- medical_procedure_code_statistics: 진료 행위 코드 통계
-- ---
CREATE TABLE medical_procedure_code_statistics (
    statistics_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    data_date DATE DEFAULT NULL,
    data_source VARCHAR(100) DEFAULT NULL,
    institution_type VARCHAR(50) NOT NULL,
    patient_count BIGINT NOT NULL,
    procedure_code VARCHAR(20) NOT NULL,
    treatment_count BIGINT NOT NULL,
    treatment_year VARCHAR(4) NOT NULL,
    PRIMARY KEY (statistics_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- treatment_department_statistics: 진료과별 진료 통계
-- ---
CREATE TABLE treatment_department_statistics (
    statistics_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    benefit_fee BIGINT NOT NULL,
    data_date DATE DEFAULT NULL,
    data_source VARCHAR(100) DEFAULT NULL,
    department_name VARCHAR(100) NOT NULL,
    medical_fee BIGINT NOT NULL,
    patient_count BIGINT NOT NULL,
    region_code VARCHAR(10) DEFAULT NULL,
    region_name VARCHAR(50) DEFAULT NULL,
    statistics_year VARCHAR(4) NOT NULL,
    treatment_count BIGINT NOT NULL,
    PRIMARY KEY (statistics_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- inpatient_statistics: 입원 통계
-- ---
CREATE TABLE inpatient_statistics (
    statistics_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    benefit_days BIGINT NOT NULL,
    benefit_fee BIGINT NOT NULL,
    data_date DATE DEFAULT NULL,
    data_source VARCHAR(100) DEFAULT NULL,
    institution_type VARCHAR(50) NOT NULL,
    medical_fee BIGINT NOT NULL,
    region_code VARCHAR(10) DEFAULT NULL,
    region_name VARCHAR(50) DEFAULT NULL,
    statistics_year VARCHAR(4) NOT NULL,
    visit_days BIGINT NOT NULL,
    PRIMARY KEY (statistics_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- kcd_code: 질병 분류 코드
-- ---
CREATE TABLE kcd_code (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    active BIT(1) NOT NULL,
    category VARCHAR(20) DEFAULT NULL,
    code VARCHAR(10) NOT NULL,
    description VARCHAR(500) DEFAULT NULL,
    name_english VARCHAR(200) DEFAULT NULL,
    name_korean VARCHAR(200) NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- dur_contraindication: 함께 쓰면 안 되는 약품 쌍
-- ---
CREATE TABLE dur_contraindication (
    dur_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '병용금기 번호',
    product_code_a VARCHAR(9) NOT NULL COMMENT '약 A 제품코드 9자리로 맞춘 값',
    product_code_b VARCHAR(9) NOT NULL COMMENT '약 B 제품코드 9자리로 맞춘 값',
    product_code_a_raw VARCHAR(20) NOT NULL COMMENT '약 A 제품코드 원본 값',
    product_code_b_raw VARCHAR(20) NOT NULL COMMENT '약 B 제품코드 원본 값',
    product_name_a VARCHAR(200) NULL COMMENT '약 A 제품명',
    product_name_b VARCHAR(200) NULL COMMENT '약 B 제품명',
    notice_no VARCHAR(20) NULL COMMENT '고시 번호',
    applied_date DATE NULL COMMENT '고시 적용일',
    reason VARCHAR(500) NULL COMMENT '금기 사유',
    PRIMARY KEY (dur_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '병용금기 약품 쌍';

-- ---
-- drug_code_mapping: 품목기준코드와 제품코드 연결
-- ---
CREATE TABLE drug_code_mapping (
    mapping_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '연결 번호',
    item_seq VARCHAR(9) NOT NULL COMMENT '품목기준코드',
    product_code VARCHAR(9) NOT NULL COMMENT '제품코드',
    cancelled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '취소된 약품 여부',
    PRIMARY KEY (mapping_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '품목기준코드와 제품코드 연결';

-- 담당 배정
-- ---
-- doctor_nurse: 의사별 담당 간호사
-- ---
CREATE TABLE doctor_nurse (
    doctor_nurse_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    doctor_id BIGINT NOT NULL,
    nurse_id BIGINT NOT NULL,
    PRIMARY KEY (doctor_nurse_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- check_in_rejection: 의사가 배정을 거절한 기록
-- ---
CREATE TABLE check_in_rejection (
    rejection_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    check_in_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rejected_at DATETIME(6) NOT NULL,
    PRIMARY KEY (rejection_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- check_in_assignment_history: 환자 배정 이력
-- ---
CREATE TABLE check_in_assignment_history (
    history_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    check_in_id BIGINT NOT NULL,
    doctor_id BIGINT DEFAULT NULL,
    actor_id BIGINT DEFAULT NULL,
    action VARCHAR(20) NOT NULL,
    reason VARCHAR(200) DEFAULT NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (history_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- check_in_reassign_grant: 환자 다시 배정 권한
-- ---
CREATE TABLE check_in_reassign_grant (
    grant_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    user_id BIGINT NOT NULL,
    active_marker INT DEFAULT NULL,
    granted_by BIGINT NOT NULL,
    reason VARCHAR(200) NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    revoked_by BIGINT DEFAULT NULL,
    revoked_at DATETIME(6) DEFAULT NULL,
    PRIMARY KEY (grant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- work_task: 업무 배정
-- ---
CREATE TABLE work_task (
    task_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '업무 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    task_type VARCHAR(30) NOT NULL COMMENT '업무 유형',
    title VARCHAR(200) NOT NULL COMMENT '제목',
    description VARCHAR(1000) DEFAULT NULL COMMENT '설명',
    priority VARCHAR(10) NOT NULL COMMENT '우선순위',
    status VARCHAR(20) NOT NULL COMMENT '상태',
    assignee_user_id BIGINT DEFAULT NULL COMMENT '담당 직원 번호',
    department_id BIGINT DEFAULT NULL COMMENT '담당 부서 번호',
    ref_type VARCHAR(30) DEFAULT NULL COMMENT '관련 업무 종류',
    ref_id VARCHAR(40) DEFAULT NULL COMMENT '관련 업무 번호',
    open_ref_key VARCHAR(120) DEFAULT NULL COMMENT '열린 업무 키 완료하면 비운다',
    due_at DATETIME(6) DEFAULT NULL COMMENT '처리 기한',
    created_by BIGINT NOT NULL COMMENT '등록한 직원 번호',
    created_at DATETIME(6) NOT NULL COMMENT '등록 시각',
    updated_at DATETIME(6) NOT NULL COMMENT '마지막 변경 시각',
    completed_at DATETIME(6) DEFAULT NULL COMMENT '완료 시각',
    version BIGINT NOT NULL DEFAULT '0' COMMENT '변경 버전',
    PRIMARY KEY (task_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '업무 배정';

-- ---
-- work_task_history: 업무 변경 이력
-- ---
CREATE TABLE work_task_history (
    history_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '이력 번호',
    task_id BIGINT NOT NULL COMMENT '업무 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    action VARCHAR(20) NOT NULL COMMENT '변경 종류',
    from_status VARCHAR(20) DEFAULT NULL COMMENT '이전 상태',
    to_status VARCHAR(20) NOT NULL COMMENT '변경 뒤 상태',
    from_assignee BIGINT DEFAULT NULL COMMENT '이전 담당 직원 번호',
    to_assignee BIGINT DEFAULT NULL COMMENT '새 담당 직원 번호',
    reason VARCHAR(200) DEFAULT NULL COMMENT '사유',
    actor_user_id BIGINT NOT NULL COMMENT '바꾼 직원 번호',
    created_at DATETIME(6) NOT NULL COMMENT '변경 시각',
    PRIMARY KEY (history_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '업무 변경 이력';

-- 동의서와 문서
-- ---
-- medical_documents: 의료 문서
-- ---
CREATE TABLE medical_documents (
    document_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '문서 번호',
    patient_no BIGINT NOT NULL COMMENT '환자 번호',
    encounter_id BIGINT NULL COMMENT '진료 번호 선택',
    document_type VARCHAR(50) NOT NULL COMMENT '문서 종류',
    current_version INT NOT NULL COMMENT '최신 버전 번호',
    status VARCHAR(20) NOT NULL COMMENT '상태',
    created_by BIGINT NOT NULL COMMENT '올린 사람',
    created_at DATETIME(6) NOT NULL COMMENT '올린 시각',
    intt_cd VARCHAR(10) NULL COMMENT '기관 코드 비어 있으면 기관을 알 수 없는 문서',
    PRIMARY KEY (document_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의료 문서';

-- ---
-- document_versions: 의료 문서 버전
-- ---
CREATE TABLE document_versions (
    version_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '버전 기록 번호',
    document_id BIGINT NOT NULL COMMENT '문서 번호',
    version_no INT NOT NULL COMMENT '버전 번호',
    sha256 CHAR(64) NOT NULL COMMENT '파일의 SHA-256 값',
    object_key VARCHAR(300) NOT NULL COMMENT '저장소 안의 파일 위치',
    content_type VARCHAR(100) NOT NULL COMMENT '파일 종류',
    size_bytes BIGINT NOT NULL COMMENT '파일 크기',
    uploaded_by BIGINT NOT NULL COMMENT '올린 사람',
    uploaded_at DATETIME(6) NOT NULL COMMENT '올린 시각',
    PRIMARY KEY (version_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의료 문서 버전';

-- ---
-- consent_templates: 전자동의서 양식
-- ---
CREATE TABLE consent_templates (
    template_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '양식 번호',
    template_code VARCHAR(40) NOT NULL COMMENT '양식 코드 예 수술 마취 수혈',
    version_no INT NOT NULL COMMENT '양식 버전 번호',
    title VARCHAR(200) NOT NULL COMMENT '양식 제목',
    body_text TEXT NOT NULL COMMENT '환자에게 보이는 안내문',
    sections_json TEXT NOT NULL COMMENT '의사가 채우는 설명 항목 목록',
    checks_json TEXT NOT NULL COMMENT '환자가 확인하는 항목 목록',
    status VARCHAR(20) NOT NULL COMMENT '초안 배포 폐기',
    created_by BIGINT NOT NULL COMMENT '만든 사람 번호',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    published_at DATETIME(6) DEFAULT NULL COMMENT '배포한 시각',
    retired_at DATETIME(6) DEFAULT NULL COMMENT '폐기한 시각',
    PRIMARY KEY (template_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '전자동의서 양식';

-- ---
-- consent_instances: 전자동의서 발행
-- ---
CREATE TABLE consent_instances (
    consent_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '동의서 번호',
    template_id BIGINT NOT NULL COMMENT '발행에 쓴 양식 번호',
    template_code VARCHAR(40) NOT NULL COMMENT '발행에 쓴 양식 코드',
    template_version INT NOT NULL COMMENT '발행에 쓴 양식 버전',
    patient_no BIGINT NOT NULL COMMENT '환자 번호',
    treatment_id BIGINT DEFAULT NULL COMMENT '진료 번호',
    status VARCHAR(20) NOT NULL COMMENT '발행 서명 확정 대체 취소',
    explanation_json TEXT COMMENT '의사가 적은 설명 내용',
    explained_by BIGINT DEFAULT NULL COMMENT '설명한 의사 번호',
    explained_at DATETIME(6) DEFAULT NULL COMMENT '설명한 시각',
    checks_json TEXT COMMENT '환자가 확인한 항목 답',
    signer_type VARCHAR(20) DEFAULT NULL COMMENT '본인 또는 대리인',
    signer_name VARCHAR(100) DEFAULT NULL COMMENT '서명한 사람 이름',
    signer_relation VARCHAR(50) DEFAULT NULL COMMENT '환자와의 관계',
    signed_by BIGINT DEFAULT NULL COMMENT '서명을 받은 직원 번호',
    signed_at DATETIME(6) DEFAULT NULL COMMENT '서명한 시각',
    confirmed_by BIGINT DEFAULT NULL COMMENT '확정한 의사 번호',
    confirmed_at DATETIME(6) DEFAULT NULL COMMENT '확정한 시각',
    document_id BIGINT DEFAULT NULL COMMENT '확정 문서 번호',
    pdf_sha256 VARCHAR(64) DEFAULT NULL COMMENT '확정 문서 해시',
    corrects_consent_id BIGINT DEFAULT NULL COMMENT '정정 대상 동의서 번호',
    correction_reason VARCHAR(200) DEFAULT NULL COMMENT '정정 사유',
    issued_by BIGINT NOT NULL COMMENT '발행한 사람 번호',
    issued_at DATETIME(6) NOT NULL COMMENT '발행한 시각',
    document_version INT DEFAULT NULL COMMENT '확정 문서 버전 번호',
    PRIMARY KEY (consent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '전자동의서 발행';

-- ---
-- consent_signatures: 전자동의서 서명
-- ---
CREATE TABLE consent_signatures (
    signature_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '서명 번호',
    consent_id BIGINT NOT NULL COMMENT '동의서 번호',
    image_png MEDIUMBLOB NOT NULL COMMENT '서명 이미지',
    image_sha256 VARCHAR(64) NOT NULL COMMENT '서명 이미지 해시',
    created_at DATETIME(6) NOT NULL COMMENT '저장한 시각',
    PRIMARY KEY (signature_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '전자동의서 서명';

-- ---
-- staff_signature: 직원 서명
-- ---
CREATE TABLE staff_signature (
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
    PRIMARY KEY (signature_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '직원 서명';

-- ---
-- medical_professional: 의료인
-- ---
CREATE TABLE medical_professional (
    professional_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '의료인 번호이고 로그인 계정이 바뀌어도 그대로다',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    created_by BIGINT DEFAULT NULL COMMENT '만든 사람이고 옮겨 온 자료는 비어 있다',
    PRIMARY KEY (professional_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의료인';

-- ---
-- medical_license: 의료인의 면허
-- ---
CREATE TABLE medical_license (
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
    PRIMARY KEY (license_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의료인의 면허';

-- ---
-- professional_account: 의료인과 로그인 계정의 연결
-- ---
CREATE TABLE professional_account (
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
    CONSTRAINT chk_professional_account_active CHECK (((link_status IN ('REQUESTED', 'APPROVED')) = (active_user IS NOT NULL))),
    CONSTRAINT chk_professional_account_approved CHECK (((link_status <> 'APPROVED') OR ((self_confirmed_at IS NOT NULL) AND (decided_by IS NOT NULL) AND (decided_at IS NOT NULL))))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의료인과 로그인 계정의 연결';

-- ---
-- medical_opinion: 의사소견서
-- ---
CREATE TABLE medical_opinion (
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
    PRIMARY KEY (opinion_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '의사소견서';

-- ---
-- visit_confirmation: 진료확인서 발급 대상
-- ---
CREATE TABLE visit_confirmation (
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
    CONSTRAINT chk_visit_confirmation_period CHECK ((visit_from <= visit_to))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '진료확인서 발급 대상';

-- ---
-- signed_document: 서명한 의료 문서
-- ---
CREATE TABLE signed_document (
    signed_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '서명 문서 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    document_kind VARCHAR(20) NOT NULL COMMENT 'PRESCRIPTION 은 처방전 OPINION 은 의사소견서 CERTIFICATE 는 진단서 VISIT_CONFIRMATION 은 진료확인서 FEE_DETAIL 은 세부산정내역서 EXAM_RESULT 는 검사결과지',
    source_id BIGINT NOT NULL COMMENT '문서의 원본 번호이고 검사결과지는 진료 번호 세부산정내역서는 수납 번호',
    version_no INT NOT NULL COMMENT '문서 판',
    patient_no BIGINT NOT NULL COMMENT '환자 번호',
    status VARCHAR(12) NOT NULL COMMENT 'ISSUED 는 발급 SUPERSEDED 는 새 판으로 바뀜 CANCELLED 는 취소',
    active_source VARCHAR(60) DEFAULT NULL COMMENT '지금 유효한 문서만 채우는 값',
    content_sha256 CHAR(64) NOT NULL COMMENT '서명한 내용의 SHA-256 값',
    sign_method VARCHAR(12) NOT NULL COMMENT 'IMAGE 는 그림 서명이며 인증서 전자서명이 아님 NONE 은 서명이 없는 문서',
    signature_id BIGINT DEFAULT NULL COMMENT '발급할 때 쓴 서명이고 서명 없는 문서는 비어 있다',
    signer_id BIGINT DEFAULT NULL COMMENT '서명한 의사이고 서명 없는 문서는 비어 있다',
    signer_name VARCHAR(50) DEFAULT NULL COMMENT '발급 당시 의사 이름이고 서명 없는 문서는 비어 있다',
    license_number VARCHAR(20) DEFAULT NULL COMMENT '발급 당시 면허번호이고 서명 없는 문서는 비어 있다',
    institution_name VARCHAR(100) NOT NULL COMMENT '발급 당시 병원 이름',
    institution_address VARCHAR(200) DEFAULT NULL COMMENT '발급 당시 병원 주소',
    institution_tel VARCHAR(20) DEFAULT NULL COMMENT '발급 당시 병원 전화번호',
    signed_at DATETIME(6) NOT NULL COMMENT '발급한 시각',
    ended_at DATETIME(6) DEFAULT NULL COMMENT '취소하거나 새 판으로 바뀐 시각',
    ended_by BIGINT DEFAULT NULL COMMENT '취소하거나 새 판을 만든 사람',
    cancel_reason VARCHAR(200) DEFAULT NULL COMMENT '취소 사유',
    issued_by BIGINT NOT NULL COMMENT '발급한 사람',
    issuer_name VARCHAR(50) NOT NULL COMMENT '발급 당시 발급한 사람 이름',
    PRIMARY KEY (signed_id),
    CONSTRAINT chk_signed_document_signature CHECK (((document_kind = 'FEE_DETAIL') AND (sign_method = 'NONE') AND (signature_id IS NULL) AND (signer_id IS NULL) AND (signer_name IS NULL) AND (license_number IS NULL)) OR ((document_kind <> 'FEE_DETAIL') AND (sign_method = 'IMAGE') AND (signature_id IS NOT NULL) AND (signer_id IS NOT NULL) AND (signer_name IS NOT NULL) AND (license_number IS NOT NULL)))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '서명한 의료 문서';

-- ---
-- signed_document_file: 서명한 의료 문서 파일
-- ---
CREATE TABLE signed_document_file (
    file_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '파일 번호',
    signed_id BIGINT NOT NULL COMMENT '서명 문서 번호',
    file_format VARCHAR(10) NOT NULL COMMENT 'PDF 는 발급 원본 DOCX 와 HWP 는 서명 없는 편집용 사본',
    object_key VARCHAR(300) NOT NULL COMMENT '저장소 안의 파일 위치',
    sha256 CHAR(64) NOT NULL COMMENT '파일의 SHA-256 값',
    size_bytes INT NOT NULL COMMENT '파일 크기',
    PRIMARY KEY (file_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '서명한 의료 문서 파일';

-- ---
-- diagnosis_certificate: 진단서
-- ---
CREATE TABLE diagnosis_certificate (
    certificate_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    certificate_number VARCHAR(20) NOT NULL,
    clinical_findings VARCHAR(1000) DEFAULT NULL,
    diagnosis_date DATE NOT NULL,
    diagnosis_name VARCHAR(200) NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    purpose VARCHAR(500) DEFAULT NULL,
    status ENUM('ISSUED','REISSUED','REVOKED') NOT NULL,
    doctor_id BIGINT NOT NULL,
    kcd_code_id BIGINT NOT NULL,
    patient_id BIGINT NOT NULL,
    PRIMARY KEY (certificate_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- diagnosis_certificate_counter: 진단서 번호 발급 카운터
-- ---
CREATE TABLE diagnosis_certificate_counter (
    counter_key VARCHAR(40) NOT NULL COMMENT '기관 코드와 날짜를 이은 카운터 키',
    current_value INT NOT NULL COMMENT '그날 마지막으로 발급한 순번',
    updated_at DATETIME(6) NOT NULL COMMENT '마지막으로 값을 바꾼 시각',
    PRIMARY KEY (counter_key),
    CONSTRAINT chk_diagnosis_certificate_counter_range CHECK ((current_value BETWEEN 0 AND 9999))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '진단서 번호 발급 카운터';

-- 수납과 권한
-- ---
-- contract: 계약처
-- ---
CREATE TABLE contract (
    contract_code BIGINT NOT NULL,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    contract_discount BIGINT DEFAULT NULL,
    contract_end_date DATE DEFAULT NULL,
    contract_manager VARCHAR(50) DEFAULT NULL,
    contract_manager_email VARCHAR(500) DEFAULT NULL,
    contract_manager_tel VARCHAR(500) DEFAULT NULL,
    contract_name VARCHAR(255) NOT NULL,
    contract_relationship VARCHAR(255) NOT NULL,
    contract_start_date DATE DEFAULT NULL,
    contract_status ENUM('ACTIVE','INACTIVE','SUSPENDED') NOT NULL,
    contract_telephone VARCHAR(500) DEFAULT NULL,
    PRIMARY KEY (contract_code),
    CONSTRAINT contract_chk_1 CHECK (((contract_discount >= 0) AND (contract_discount <= 100)))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- contract_relay: 환자와 계약처 연결
-- ---
CREATE TABLE contract_relay (
    contract_relay_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    is_active BIT(1) NOT NULL,
    relay_end_date DATE DEFAULT NULL,
    relay_start_date DATE DEFAULT NULL,
    contract_code BIGINT NOT NULL,
    patient_no BIGINT NOT NULL,
    PRIMARY KEY (contract_relay_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- medical_fee: 진료비 항목
-- ---
CREATE TABLE medical_fee (
    medical_fee_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    medical_fee_amount BIGINT DEFAULT NULL,
    quantity INT NOT NULL,
    medical_type_id BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    coverage_kind VARCHAR(20) DEFAULT NULL COMMENT '진료비를 넣을 때의 급여 구분',
    PRIMARY KEY (medical_fee_id),
    CONSTRAINT medical_fee_chk_1 CHECK ((quantity >= 1))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- payment: 수납
-- ---
CREATE TABLE payment (
    payment_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    approval_date DATETIME(6) DEFAULT NULL,
    approval_number VARCHAR(50) DEFAULT NULL,
    cancel_reason TEXT,
    card_company VARCHAR(50) DEFAULT NULL,
    payment_amount BIGINT DEFAULT NULL,
    payment_current_money BIGINT DEFAULT NULL,
    payment_date DATETIME(6) NOT NULL,
    payment_insurance_money BIGINT DEFAULT NULL,
    payment_method ENUM('BANK_TRANSFER','CARD','CASH','MOBILE') DEFAULT NULL,
    payment_remain_money BIGINT DEFAULT NULL,
    payment_self_pay BIGINT DEFAULT NULL,
    payment_status ENUM('CANCELLED','PAID','PARTIAL','REFUNDED','UNPAID') NOT NULL,
    payment_total_amount BIGINT DEFAULT NULL,
    refund_amount BIGINT DEFAULT NULL,
    refund_date DATETIME(6) DEFAULT NULL,
    refund_method ENUM('BANK_TRANSFER','CARD','CASH','MOBILE') DEFAULT NULL,
    patient_no BIGINT DEFAULT NULL,
    treatment_id BIGINT NOT NULL,
    received_checked BIT(1) NOT NULL DEFAULT b'0',
    completion_notified_at DATETIME(6) DEFAULT NULL,
    self_pay_rate DOUBLE DEFAULT NULL,
    contract_discount_rate BIGINT DEFAULT NULL,
    PRIMARY KEY (payment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- payment_transaction: 실제로 받은 돈과 돌려준 돈
-- ---
CREATE TABLE payment_transaction (
    transaction_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) DEFAULT NULL,
    payment_id BIGINT NOT NULL,
    transaction_type VARCHAR(10) NOT NULL,
    amount BIGINT NOT NULL,
    payment_method VARCHAR(20) DEFAULT NULL,
    approval_number VARCHAR(50) DEFAULT NULL,
    request_key VARCHAR(100) DEFAULT NULL,
    actor_id BIGINT DEFAULT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (transaction_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- payment_recovery_attempt: 결제 복구 시도 기록
-- ---
CREATE TABLE payment_recovery_attempt (
    treatment_id BIGINT NOT NULL COMMENT '진료 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    attempts INT NOT NULL COMMENT '실패한 횟수',
    last_error_type VARCHAR(200) DEFAULT NULL COMMENT '마지막 실패의 오류 종류',
    last_attempt_at DATETIME(6) NOT NULL COMMENT '마지막으로 시도한 시각',
    PRIMARY KEY (treatment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '결제 복구 시도 기록';

-- ---
-- payment_recalculation_issue: 다시 계산하지 못한 수납
-- ---
CREATE TABLE payment_recalculation_issue (
    issue_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) DEFAULT NULL,
    payment_id BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    reason VARCHAR(30) NOT NULL,
    status VARCHAR(10) NOT NULL,
    failure_count INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    resolved_at DATETIME(6) DEFAULT NULL,
    PRIMARY KEY (issue_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- certificate_fee: 제증명 수수료
-- ---
CREATE TABLE certificate_fee (
    fee_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '수수료 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    doc_type VARCHAR(30) NOT NULL COMMENT '문서 종류',
    certificate_id BIGINT NOT NULL COMMENT '진단서 번호',
    certificate_number VARCHAR(40) NOT NULL COMMENT '진단서 발급번호',
    patient_no BIGINT NOT NULL COMMENT '환자 번호',
    billed_amount BIGINT NOT NULL COMMENT '청구 금액',
    policy_version VARCHAR(40) NOT NULL COMMENT '청구 때 적용한 정책 버전',
    status VARCHAR(20) NOT NULL COMMENT '상태',
    payment_method VARCHAR(20) DEFAULT NULL COMMENT '결제 수단',
    approval_number VARCHAR(40) DEFAULT NULL COMMENT '승인 번호',
    active_key VARCHAR(80) DEFAULT NULL COMMENT '유효한 청구 키 취소되면 비움 같은 진단서에 유효한 청구는 하나만',
    paid_amount BIGINT DEFAULT NULL COMMENT '수납 금액 청구 금액과 같아야 함',
    payment_source VARCHAR(20) DEFAULT NULL COMMENT '수납 기록 출처 직원이 직접 입력하면 수동 입력',
    verification_status VARCHAR(30) DEFAULT NULL COMMENT '외부 결제 확인 상태 연동 전에는 외부 확인 안 됨',
    approval_key VARCHAR(120) DEFAULT NULL COMMENT '같은 기관 같은 수단 같은 날 승인 번호 중복 방지 키',
    refund_required TINYINT(1) NOT NULL DEFAULT '0' COMMENT '환불 필요 표시 환불 완료가 아님',
    refund_required_at DATETIME(6) DEFAULT NULL COMMENT '환불 필요로 표시한 시각',
    refund_required_reason VARCHAR(200) DEFAULT NULL COMMENT '환불 필요 사유',
    paid_by BIGINT DEFAULT NULL COMMENT '수납한 직원 번호',
    paid_at DATETIME(6) DEFAULT NULL COMMENT '수납 시각',
    closed_by BIGINT DEFAULT NULL COMMENT '취소 면제 환불을 처리한 직원 번호',
    closed_at DATETIME(6) DEFAULT NULL COMMENT '취소 면제 환불 시각',
    close_reason VARCHAR(200) DEFAULT NULL COMMENT '취소 면제 환불 사유',
    version BIGINT NOT NULL COMMENT '변경 확인용 버전',
    created_by BIGINT NOT NULL COMMENT '청구한 직원 번호',
    created_at DATETIME(6) NOT NULL COMMENT '청구 시각',
    PRIMARY KEY (fee_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '제증명 수수료';

-- ---
-- parking_exemption_pass: 주차 면제권
-- ---
CREATE TABLE parking_exemption_pass (
    pass_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '면제권 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    certificate_id BIGINT NOT NULL COMMENT '진단서 번호',
    certificate_number VARCHAR(40) NOT NULL COMMENT '진단서 발급번호',
    patient_no BIGINT NOT NULL COMMENT '환자 번호',
    vehicle_no_enc VARCHAR(500) DEFAULT NULL COMMENT '차량번호 암호문 파기하면 비어 있음',
    vehicle_no_hmac CHAR(64) DEFAULT NULL COMMENT '차량번호 중복 확인용 해시 파기하면 비어 있음',
    vehicle_no_masked VARCHAR(30) NOT NULL COMMENT '가린 차량번호',
    exempt_minutes INT NOT NULL COMMENT '발급 때 정한 면제 시간 분',
    pass_date DATE NOT NULL COMMENT '발급 날짜 기관 시간대 기준',
    valid_until DATETIME(6) NOT NULL COMMENT '이 시각 전까지만 사용 가능',
    zone_id VARCHAR(40) NOT NULL COMMENT '날짜 기준 시간대',
    policy_version VARCHAR(40) NOT NULL COMMENT '발급 때 적용한 정책 버전',
    status VARCHAR(20) NOT NULL COMMENT '상태',
    settlement_status VARCHAR(20) NOT NULL COMMENT '외부 정산 상태 연동 전에는 연동 없음',
    version BIGINT NOT NULL COMMENT '변경 확인용 버전',
    source_once_key VARCHAR(80) NOT NULL COMMENT '한 진단서에 한 번만 발급하기 위한 키',
    active_patient_day_key VARCHAR(100) DEFAULT NULL COMMENT '같은 날 같은 환자 한 번만 발급하기 위한 키',
    active_vehicle_day_key VARCHAR(120) DEFAULT NULL COMMENT '같은 날 같은 차량 한 번만 발급하기 위한 키',
    issued_by BIGINT NOT NULL COMMENT '발급한 직원 번호',
    issued_at DATETIME(6) NOT NULL COMMENT '발급 시각',
    used_by BIGINT DEFAULT NULL COMMENT '사용 처리한 직원 번호',
    used_at DATETIME(6) DEFAULT NULL COMMENT '사용 시각',
    cancelled_by BIGINT DEFAULT NULL COMMENT '취소한 직원 번호 자동 취소는 비어 있음',
    cancelled_at DATETIME(6) DEFAULT NULL COMMENT '취소 시각',
    cancel_reason VARCHAR(200) DEFAULT NULL COMMENT '취소 사유',
    closed_at DATETIME(6) DEFAULT NULL COMMENT '사용 취소 만료로 끝난 시각',
    vehicle_purged_at DATETIME(6) DEFAULT NULL COMMENT '차량번호 원문을 파기한 시각',
    PRIMARY KEY (pass_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '주차 면제권';

-- ---
-- parking_exemption_incident: 주차 면제권 이상 처리 기록
-- ---
CREATE TABLE parking_exemption_incident (
    incident_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '이상 처리 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '기관 코드',
    pass_id BIGINT NOT NULL COMMENT '면제권 번호',
    incident_type VARCHAR(40) NOT NULL COMMENT '이상 종류',
    detail VARCHAR(200) DEFAULT NULL COMMENT '내용',
    created_at DATETIME(6) NOT NULL COMMENT '기록 시각',
    PRIMARY KEY (incident_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '주차 면제권 이상 처리 기록';

-- ---
-- finance_permission_grant: 업무 권한 부여
-- ---
CREATE TABLE finance_permission_grant (
    grant_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    user_id BIGINT NOT NULL,
    permission VARCHAR(40) NOT NULL,
    active_marker INT DEFAULT NULL,
    granted_by BIGINT NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    grant_reason VARCHAR(200) NOT NULL,
    revoked_by BIGINT DEFAULT NULL,
    revoked_at DATETIME(6) DEFAULT NULL,
    PRIMARY KEY (grant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- finance_permission_denial: 업무 권한 거부 기록
-- ---
CREATE TABLE finance_permission_denial (
    denial_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    user_id BIGINT NOT NULL,
    permission VARCHAR(40) NOT NULL,
    denied_on DATE NOT NULL,
    attempt_count BIGINT NOT NULL,
    first_denied_at DATETIME(6) NOT NULL,
    last_denied_at DATETIME(6) NOT NULL,
    PRIMARY KEY (denial_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 검사와 장비
-- ---
-- examination: 검사 종류
-- ---
CREATE TABLE examination (
    examination_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    examination_constraints TEXT,
    examination_location VARCHAR(100) NOT NULL,
    examination_name VARCHAR(100) NOT NULL,
    examination_price BIGINT NOT NULL,
    examination_type VARCHAR(50) NOT NULL,
    equipment_id BIGINT DEFAULT NULL,
    examination_code VARCHAR(30) DEFAULT NULL COMMENT '검사코드',
    result_unit VARCHAR(30) DEFAULT NULL COMMENT '결과 단위',
    reference_range VARCHAR(100) DEFAULT NULL COMMENT '참고치',
    PRIMARY KEY (examination_id),
    CONSTRAINT examination_chk_1 CHECK ((examination_price >= 0))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- examination_schedule: 검사 일정
-- ---
CREATE TABLE examination_schedule (
    examination_schedule_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    examination_date DATE DEFAULT NULL,
    examination_id BIGINT NOT NULL,
    patient_no BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (examination_schedule_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- examination_result: 검사 결과
-- ---
CREATE TABLE examination_result (
    examination_result_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    examination_date DATE DEFAULT NULL,
    examination_normal BIT(1) DEFAULT NULL,
    examination_notes TEXT,
    examination_result TEXT,
    examination_id BIGINT NOT NULL,
    patient_no BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    cancelled_at DATETIME(6) DEFAULT NULL,
    cancelled_by BIGINT DEFAULT NULL,
    cancel_reason VARCHAR(200) DEFAULT NULL,
    result_unit VARCHAR(30) DEFAULT NULL COMMENT '확정할 때의 결과 단위',
    reference_range VARCHAR(100) DEFAULT NULL COMMENT '확정할 때의 참고치',
    confirmed_at DATETIME(6) DEFAULT NULL COMMENT '결과를 확정한 시각',
    confirmed_by BIGINT DEFAULT NULL COMMENT '결과를 확정한 의사',
    PRIMARY KEY (examination_result_id),
    CONSTRAINT chk_examination_result_confirm CHECK (((confirmed_at IS NULL) = (confirmed_by IS NULL)))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- examination_journal: 검사 일지
-- ---
CREATE TABLE examination_journal (
    examination_journal_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    examination_equipment_usage BIT(1) DEFAULT NULL,
    examination_notes TEXT,
    examination_time DATETIME(6) DEFAULT NULL,
    equipment_id BIGINT NOT NULL,
    examination_id BIGINT NOT NULL,
    patient_no BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    cancelled_at DATETIME(6) DEFAULT NULL,
    cancelled_by BIGINT DEFAULT NULL,
    cancel_reason VARCHAR(200) DEFAULT NULL,
    PRIMARY KEY (examination_journal_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- blood_bank: 혈액형 기록
-- ---
CREATE TABLE blood_bank (
    blood_bank_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    blood_type VARCHAR(10) DEFAULT NULL,
    examination_time DATETIME(6) DEFAULT NULL,
    examination_id BIGINT NOT NULL,
    patient_no BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    cancelled_at DATETIME(6) DEFAULT NULL,
    cancelled_by BIGINT DEFAULT NULL,
    cancel_reason VARCHAR(200) DEFAULT NULL,
    PRIMARY KEY (blood_bank_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- equipment: 장비
-- ---
CREATE TABLE equipment (
    equipment_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    equipment_location VARCHAR(100) NOT NULL,
    equipment_manufacturer VARCHAR(100) NOT NULL,
    equipment_name VARCHAR(100) NOT NULL,
    equipment_product_number VARCHAR(100) NOT NULL,
    equipment_schedule DATE DEFAULT NULL,
    equipment_state VARCHAR(20) NOT NULL,
    PRIMARY KEY (equipment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- equipment_integration: 장비 연동 설정
-- ---
CREATE TABLE equipment_integration (
    integration_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    api_key VARCHAR(500) DEFAULT NULL,
    api_secret VARCHAR(500) DEFAULT NULL,
    fhir_endpoint_url VARCHAR(500) DEFAULT NULL,
    his_endpoint_url VARCHAR(500) DEFAULT NULL,
    hl7_endpoint_url VARCHAR(500) DEFAULT NULL,
    integration_config TEXT,
    integration_protocol ENUM('CUSTOM','DICOM','FHIR','HL7','REST','SOAP') NOT NULL,
    integration_status ENUM('ACTIVE','ERROR','INACTIVE','TESTING') NOT NULL,
    integration_type ENUM('EMR','HIS','LIS','PACS','RIS') NOT NULL,
    last_sync_time DATETIME(6) DEFAULT NULL,
    equipment_id BIGINT NOT NULL,
    PRIMARY KEY (integration_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- equipment_journal: 장비 일지
-- ---
CREATE TABLE equipment_journal (
    equipment_journal_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    equipment_inspection_date DATE DEFAULT NULL,
    equipment_inspection_notes TEXT,
    equipment_inspection_records TEXT,
    equipment_inspection_result TEXT,
    equipment_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (equipment_journal_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- hl7_inbound_messages: HL7 수신 메시지 기록
-- ---
CREATE TABLE hl7_inbound_messages (
    message_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '수신 기록 번호',
    control_id VARCHAR(20) CHARACTER SET UTF8MB4 COLLATE utf8mb4_bin NOT NULL COMMENT '메시지 제어 번호',
    payload_sha256 VARCHAR(64) NOT NULL COMMENT '메시지 내용 해시',
    message_type VARCHAR(10) NOT NULL COMMENT '메시지 종류 예 ADT A04',
    sending_app VARCHAR(50) NOT NULL DEFAULT '' COMMENT '보낸 시스템',
    sending_facility VARCHAR(50) NOT NULL DEFAULT '' COMMENT '보낸 기관',
    ack_code VARCHAR(2) NOT NULL COMMENT '응답 코드',
    ack_message VARCHAR(500) NOT NULL COMMENT '돌려준 응답 전문',
    received_by BIGINT NOT NULL COMMENT '받은 사용자 번호',
    received_at DATETIME(6) NOT NULL COMMENT '받은 시각',
    PRIMARY KEY (message_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'HL7 수신 메시지 기록';

-- ---
-- health_checkup_institution: 건강검진 기관
-- ---
CREATE TABLE health_checkup_institution (
    institution_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    address VARCHAR(500) NOT NULL,
    data_date DATE DEFAULT NULL,
    data_source VARCHAR(100) DEFAULT NULL,
    institution_name VARCHAR(200) NOT NULL,
    institution_type VARCHAR(50) NOT NULL,
    is_active BIT(1) NOT NULL,
    latitude DOUBLE DEFAULT NULL,
    longitude DOUBLE DEFAULT NULL,
    phone_number VARCHAR(20) DEFAULT NULL,
    region_code VARCHAR(10) DEFAULT NULL,
    region_name VARCHAR(50) DEFAULT NULL,
    sido VARCHAR(50) DEFAULT NULL,
    sigungu VARCHAR(50) DEFAULT NULL,
    PRIMARY KEY (institution_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 장애 정보
-- ---
-- disability: 환자 장애 정보
-- ---
CREATE TABLE disability (
    disability_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    disability_device_type VARCHAR(100) DEFAULT NULL,
    disability_grade VARCHAR(10) NOT NULL,
    disability_type VARCHAR(50) DEFAULT NULL,
    assistive_device_YN BIT(1) NOT NULL,
    patient_no BIGINT NOT NULL,
    PRIMARY KEY (disability_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- disability_care_institution: 장애인 진료 기관
-- ---
CREATE TABLE disability_care_institution (
    institution_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    address VARCHAR(500) NOT NULL,
    institution_name VARCHAR(200) NOT NULL,
    institution_type VARCHAR(20) NOT NULL,
    is_active BIT(1) NOT NULL,
    latitude DOUBLE DEFAULT NULL,
    longitude DOUBLE DEFAULT NULL,
    service_type VARCHAR(50) NOT NULL,
    sido VARCHAR(50) DEFAULT NULL,
    sigungu VARCHAR(50) DEFAULT NULL,
    PRIMARY KEY (institution_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 게시판과 쪽지
-- ---
-- board: 게시글
-- ---
CREATE TABLE board (
    board_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    board_type ENUM('DEPARTMENT','GENERAL','NOTICE','MANUAL') NOT NULL,
    comment_count BIGINT NOT NULL,
    content TEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    deleted BIT(1) NOT NULL,
    like_count BIGINT NOT NULL,
    notice_type ENUM('ALERT','GENERAL') DEFAULT NULL,
    title VARCHAR(200) NOT NULL,
    updated_at DATETIME(6) DEFAULT NULL,
    view_count BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    department_id BIGINT DEFAULT NULL,
    end_date DATE DEFAULT NULL COMMENT '공지 종료일',
    PRIMARY KEY (board_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- board_comment: 게시글 댓글
-- ---
CREATE TABLE board_comment (
    comment_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    content VARCHAR(1000) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    deleted BIT(1) NOT NULL,
    updated_at DATETIME(6) DEFAULT NULL,
    user_id BIGINT NOT NULL,
    board_id BIGINT NOT NULL,
    parent_comment_id BIGINT DEFAULT NULL,
    PRIMARY KEY (comment_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- board_file: 게시글 첨부 파일
-- ---
CREATE TABLE board_file (
    file_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    content_type VARCHAR(100) DEFAULT NULL,
    deleted BIT(1) NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    file_size BIGINT NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    saved_filename VARCHAR(255) NOT NULL,
    board_id BIGINT NOT NULL,
    PRIMARY KEY (file_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- board_hashtag: 게시글 해시태그
-- ---
CREATE TABLE board_hashtag (
    hashtag_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    tag VARCHAR(50) NOT NULL,
    board_id BIGINT NOT NULL,
    PRIMARY KEY (hashtag_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- board_like: 게시글 좋아요
-- ---
CREATE TABLE board_like (
    like_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    created_at DATETIME(6) NOT NULL,
    board_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (like_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- board_view: 게시글 조회 기록
-- ---
CREATE TABLE board_view (
    view_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    viewed_at DATETIME(6) NOT NULL,
    board_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (view_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- message: 쪽지
-- ---
CREATE TABLE message (
    message_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    content TEXT NOT NULL,
    subject VARCHAR(200) NOT NULL,
    read_at DATETIME(6) DEFAULT NULL,
    receiver_deleted BIT(1) NOT NULL,
    sender_deleted BIT(1) NOT NULL,
    sent_at DATETIME(6) NOT NULL,
    status ENUM('DELETED','READ','SENT') NOT NULL,
    receiver_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    PRIMARY KEY (message_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- message_read: 쪽지 읽음 기록
-- ---
CREATE TABLE message_read (
    read_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    read_at DATETIME(6) NOT NULL,
    message_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (read_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 근태와 일정
-- ---
-- attendance: 근태
-- ---
CREATE TABLE attendance (
    attendance_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    attendance_time DATETIME(6) NOT NULL,
    attendance_type ENUM('AWAY','CHECK_IN','CHECK_OUT','EDUCATION','FIELD_WORK','MEAL','TREATMENT') NOT NULL,
    end_time DATETIME(6) DEFAULT NULL,
    location VARCHAR(200) DEFAULT NULL,
    remarks VARCHAR(500) DEFAULT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (attendance_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- leave: 휴가
-- ---
CREATE TABLE `leave` (
    leave_id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    end_date DATE NOT NULL,
    leave_type ENUM('ANNUAL','ETC','SICK') NOT NULL,
    reason VARCHAR(500) DEFAULT NULL,
    start_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (leave_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- leave_history: 휴진 처리 이력
-- ---
CREATE TABLE leave_history (
    history_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '이력 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '병원 코드',
    leave_id BIGINT NOT NULL COMMENT '휴진 번호',
    action VARCHAR(20) NOT NULL COMMENT '승인과 거절과 취소 구분',
    actor_id BIGINT NOT NULL COMMENT '처리한 직원 번호',
    reason VARCHAR(200) DEFAULT NULL COMMENT '취소한 까닭',
    occurred_at DATETIME(6) NOT NULL COMMENT '처리한 때',
    PRIMARY KEY (history_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '휴진 처리 이력';

-- ---
-- recess: 휴진
-- ---
CREATE TABLE recess (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    recess_end DATETIME(6) NOT NULL,
    recess_reason VARCHAR(255) DEFAULT NULL,
    recess_start DATETIME(6) NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- holiday: 공휴일
-- ---
CREATE TABLE holiday (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_date DATETIME(6) DEFAULT NULL,
    intt_cd VARCHAR(10) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    holiday_date DATE NOT NULL,
    holiday_national BIT(1) NOT NULL,
    holiday_reason VARCHAR(255) DEFAULT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ---
-- work_schedule: 내 일정
-- ---
CREATE TABLE work_schedule (
    schedule_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '일정 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '병원 코드',
    user_id BIGINT NOT NULL COMMENT '일정을 적은 직원 번호',
    schedule_type VARCHAR(20) NOT NULL COMMENT '개인과 교육과 출장 구분',
    title VARCHAR(100) NOT NULL COMMENT '제목',
    place VARCHAR(100) DEFAULT NULL COMMENT '장소',
    memo VARCHAR(500) DEFAULT NULL COMMENT '메모',
    start_at DATETIME(6) NOT NULL COMMENT '시작하는 때',
    end_at DATETIME(6) NOT NULL COMMENT '끝나는 때',
    cancelled_at DATETIME(6) DEFAULT NULL COMMENT '취소한 때',
    created_date DATETIME(6) DEFAULT NULL COMMENT '등록한 때',
    last_modified_date DATETIME(6) DEFAULT NULL COMMENT '마지막으로 바꾼 때',
    PRIMARY KEY (schedule_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '내 일정';

-- 교육과 설문
-- ---
-- education_course: 교육 과정
-- ---
CREATE TABLE education_course (
    course_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '교육 과정 번호',
    title VARCHAR(200) NOT NULL COMMENT '교육 과정 이름',
    mandatory TINYINT(1) NOT NULL DEFAULT '0' COMMENT '의무 교육 여부',
    due_date DATE DEFAULT NULL COMMENT '이수 기한',
    created_date DATETIME(6) DEFAULT NULL COMMENT '만든 시각',
    last_modified_date DATETIME(6) DEFAULT NULL COMMENT '마지막으로 바꾼 시각',
    intt_cd VARCHAR(10) DEFAULT NULL COMMENT '기관 코드',
    PRIMARY KEY (course_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '교육 과정';

-- ---
-- education_record: 교육 이수 기록
-- ---
CREATE TABLE education_record (
    record_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '이수 기록 번호',
    course_id BIGINT NOT NULL COMMENT '교육 과정 번호',
    user_id BIGINT NOT NULL COMMENT '제출한 직원 번호',
    completed_date DATE NOT NULL COMMENT '이수한 날짜',
    content VARCHAR(1000) DEFAULT NULL COMMENT '이수 내용',
    status VARCHAR(20) NOT NULL COMMENT '제출 확인 반려 상태',
    reviewer_id BIGINT DEFAULT NULL COMMENT '확인한 사람 번호',
    reviewed_at DATETIME(6) DEFAULT NULL COMMENT '확인한 시각',
    reject_reason VARCHAR(500) DEFAULT NULL COMMENT '반려 사유',
    created_date DATETIME(6) DEFAULT NULL COMMENT '만든 시각',
    last_modified_date DATETIME(6) DEFAULT NULL COMMENT '마지막으로 바꾼 시각',
    intt_cd VARCHAR(10) DEFAULT NULL COMMENT '기관 코드',
    PRIMARY KEY (record_id),
    CONSTRAINT chk_education_record_status CHECK ((status IN ('SUBMITTED','CONFIRMED','REJECTED')))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '교육 이수 기록';

-- ---
-- survey: 설문
-- ---
CREATE TABLE survey (
    survey_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    survey_type VARCHAR(10) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(1000) DEFAULT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (survey_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- survey_question: 설문 문항
-- ---
CREATE TABLE survey_question (
    question_id BIGINT NOT NULL AUTO_INCREMENT,
    survey_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    sort_no INT NOT NULL,
    question_type VARCHAR(10) NOT NULL,
    content VARCHAR(500) NOT NULL,
    required TINYINT(1) NOT NULL,
    PRIMARY KEY (question_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- survey_choice: 객관식 문항의 선택지
-- ---
CREATE TABLE survey_choice (
    choice_id BIGINT NOT NULL AUTO_INCREMENT,
    question_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    sort_no INT NOT NULL,
    content VARCHAR(200) NOT NULL,
    PRIMARY KEY (choice_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- survey_target: 설문 대상
-- ---
CREATE TABLE survey_target (
    target_id BIGINT NOT NULL AUTO_INCREMENT,
    survey_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    target_ref BIGINT NOT NULL,
    assignee_user_id BIGINT DEFAULT NULL,
    status VARCHAR(10) NOT NULL,
    answered_at DATETIME(6) DEFAULT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (target_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- survey_answer: 설문 응답
-- ---
CREATE TABLE survey_answer (
    answer_id BIGINT NOT NULL AUTO_INCREMENT,
    target_id BIGINT NOT NULL,
    survey_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    choice_no INT NOT NULL,
    scale_value INT DEFAULT NULL,
    text_value TEXT,
    PRIMARY KEY (answer_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- survey_manager_grant: 예전 설문 관리 권한
-- ---
CREATE TABLE survey_manager_grant (
    grant_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    user_id BIGINT NOT NULL,
    active_marker INT DEFAULT NULL,
    granted_by BIGINT NOT NULL,
    reason VARCHAR(200) NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    revoked_by BIGINT DEFAULT NULL,
    revoked_at DATETIME(6) DEFAULT NULL,
    PRIMARY KEY (grant_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- 즐겨찾기
-- ---
-- shared_favorite: 병원이 함께 쓰는 즐겨찾기
-- ---
CREATE TABLE shared_favorite (
    favorite_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) DEFAULT NULL,
    role_type VARCHAR(20) NOT NULL,
    menu_key VARCHAR(50) NOT NULL,
    created_date DATETIME(6) DEFAULT NULL,
    last_modified_date DATETIME(6) DEFAULT NULL,
    PRIMARY KEY (favorite_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- ---
-- work_site: 업무 사이트
-- ---
CREATE TABLE work_site (
    site_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '사이트 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '병원 코드',
    site_name VARCHAR(50) NOT NULL COMMENT '화면에 보이는 이름',
    site_url VARCHAR(500) NOT NULL COMMENT '사이트 주소',
    created_date DATETIME(6) DEFAULT NULL COMMENT '등록한 때',
    last_modified_date DATETIME(6) DEFAULT NULL COMMENT '마지막으로 바꾼 때',
    PRIMARY KEY (site_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '업무 사이트';

-- ---
-- work_site_role: 업무 사이트를 볼 권한
-- ---
CREATE TABLE work_site_role (
    site_id BIGINT NOT NULL COMMENT '사이트 번호',
    role_type VARCHAR(20) NOT NULL COMMENT '볼 수 있는 권한',
    PRIMARY KEY (site_id, role_type)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '업무 사이트를 볼 권한';

-- 인공지능 운영
-- ---
-- ai_control: AI 사용 스위치
-- ---
CREATE TABLE ai_control (
    scope_key VARCHAR(64) NOT NULL COMMENT '범위 이름 예 GLOBAL 또는 TASK 뒤에 작업 이름',
    enabled TINYINT(1) NOT NULL DEFAULT '0' COMMENT '켜짐 여부',
    reason VARCHAR(200) DEFAULT NULL COMMENT '바꾼 사유',
    updated_by BIGINT DEFAULT NULL COMMENT '바꾼 관리자 번호',
    updated_at DATETIME(6) NOT NULL COMMENT '바꾼 시각',
    PRIMARY KEY (scope_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 사용 스위치';

-- ---
-- ai_budget_usage: AI 비용 사용량
-- ---
CREATE TABLE ai_budget_usage (
    period_key VARCHAR(10) NOT NULL COMMENT '기간 키',
    period_type VARCHAR(10) NOT NULL COMMENT '기간 종류 DAY 또는 MONTH',
    used_won DECIMAL(14,4) NOT NULL DEFAULT '0.0000' COMMENT '정산을 마친 금액',
    reserved_won DECIMAL(14,4) NOT NULL DEFAULT '0.0000' COMMENT '호출 전에 잡아 둔 금액',
    updated_at DATETIME(6) NOT NULL COMMENT '마지막으로 바뀐 시각',
    PRIMARY KEY (period_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 비용 사용량';

-- ---
-- ai_call_record: AI 호출 기록
-- ---
CREATE TABLE ai_call_record (
    call_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '호출 기록 번호',
    request_id VARCHAR(36) NOT NULL COMMENT '같은 요청을 묶는 번호',
    task_name VARCHAR(40) NOT NULL COMMENT '작업 종류',
    source_name VARCHAR(40) DEFAULT NULL COMMENT '입력을 만든 곳',
    provider VARCHAR(20) DEFAULT NULL COMMENT '제공사',
    status VARCHAR(10) NOT NULL COMMENT '상태',
    outcome VARCHAR(40) DEFAULT NULL COMMENT '결과 또는 막힌 사유',
    day_key VARCHAR(10) DEFAULT NULL COMMENT '비용을 잡은 날짜 키',
    month_key VARCHAR(10) DEFAULT NULL COMMENT '비용을 잡은 달 키',
    estimated_won DECIMAL(14,4) NOT NULL DEFAULT '0.0000' COMMENT '예상 비용',
    actual_won DECIMAL(14,4) DEFAULT NULL COMMENT '실제 비용',
    input_tokens INT DEFAULT NULL COMMENT '입력 토큰 수',
    output_tokens INT DEFAULT NULL COMMENT '출력 토큰 수',
    latency_millis BIGINT DEFAULT NULL COMMENT '걸린 시간',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    settled_at DATETIME(6) DEFAULT NULL COMMENT '정산한 시각',
    PRIMARY KEY (call_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 호출 기록';

-- ---
-- ai_job_run: AI 작업 실행 기록
-- ---
CREATE TABLE ai_job_run (
    run_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '실행 기록 번호',
    job_name VARCHAR(60) NOT NULL COMMENT '작업 이름',
    window_key VARCHAR(20) NOT NULL COMMENT '실행 구간 예 날짜',
    status VARCHAR(12) NOT NULL COMMENT 'RUNNING SUCCEEDED FAILED 중 하나',
    owner_token VARCHAR(36) NOT NULL COMMENT '작업을 맡은 실행 표시',
    attempt INT NOT NULL DEFAULT '1' COMMENT '맡은 횟수',
    lease_until DATETIME(6) NOT NULL COMMENT '맡은 상태가 끝나는 시각',
    started_at DATETIME(6) NOT NULL COMMENT '시작 시각',
    finished_at DATETIME(6) DEFAULT NULL COMMENT '끝난 시각',
    result_count INT DEFAULT NULL COMMENT '처리 건수',
    error_code VARCHAR(60) DEFAULT NULL COMMENT '실패 분류',
    PRIMARY KEY (run_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = 'AI 작업 실행 기록';

-- ---
-- ai_review_item: 데이터 점검 결과
-- ---
CREATE TABLE ai_review_item (
    item_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '점검 결과 번호',
    rule_code VARCHAR(60) NOT NULL COMMENT '점검 규칙 이름',
    target_type VARCHAR(30) NOT NULL COMMENT '대상 종류',
    target_id BIGINT NOT NULL COMMENT '대상 번호',
    detail VARCHAR(200) DEFAULT NULL COMMENT '찾은 내용 설명',
    status VARCHAR(10) NOT NULL COMMENT 'PENDING APPROVED REJECTED 중 하나',
    detected_window VARCHAR(20) NOT NULL COMMENT '처음 찾은 작업 구간',
    decided_by BIGINT DEFAULT NULL COMMENT '판단한 관리자 번호',
    decided_at DATETIME(6) DEFAULT NULL COMMENT '판단한 시각',
    decision_note VARCHAR(200) DEFAULT NULL COMMENT '판단 메모',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    PRIMARY KEY (item_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '데이터 점검 결과';

-- 통계
-- ---
-- statistics_cleanup_gate: 수납 통계 정리 문
-- ---
CREATE TABLE statistics_cleanup_gate (
    basis VARCHAR(100) NOT NULL COMMENT '수납 통계를 세는 기준 이름',
    auto_enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '자동 정리를 켰는지 나타내며 처음은 끔',
    stop_reason VARCHAR(200) DEFAULT NULL COMMENT '자동 정리를 멈춘 까닭',
    changed_at DATETIME(6) NOT NULL COMMENT '마지막으로 바꾼 시각',
    PRIMARY KEY (basis)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '수납 통계 정리 문';

-- ---
-- statistics_result_use: 수납 통계 결과를 읽는 중이라는 표시
-- ---
CREATE TABLE statistics_result_use (
    use_id CHAR(36) NOT NULL COMMENT '요청마다 붙는 표시 번호이고 ClickHouse 조회 번호의 앞부분이다',
    result_no BIGINT UNSIGNED NOT NULL COMMENT '읽는 결과 번호',
    app_run CHAR(36) NOT NULL COMMENT '앱을 켤 때마다 새로 붙는 번호',
    host VARCHAR(255) NOT NULL COMMENT '앱이 도는 컴퓨터 이름',
    process_id BIGINT NOT NULL COMMENT '앱의 프로세스 번호',
    state VARCHAR(10) NOT NULL COMMENT 'USING 은 읽는 중 ENDING 은 ClickHouse 조회가 끝났는지 모름',
    sent_count INT NOT NULL COMMENT '끝을 모르게 된 때까지 보낸 조회 수',
    started_at DATETIME(6) NOT NULL COMMENT '표시를 남긴 시각',
    PRIMARY KEY (use_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '수납 통계 결과를 읽는 중이라는 표시';

-- ---
-- statistics_result_cleanup: 새 요청이 고를 수 없게 닫은 수납 통계 결과
-- ---
CREATE TABLE statistics_result_cleanup (
    result_no BIGINT UNSIGNED NOT NULL COMMENT '닫은 결과 번호',
    state VARCHAR(10) NOT NULL COMMENT 'CLOSED 는 닫음 DROPPED 는 표를 지움',
    daily_uuid CHAR(36) DEFAULT NULL COMMENT '청구 표의 고유 번호',
    transaction_uuid CHAR(36) DEFAULT NULL COMMENT '거래 표의 고유 번호',
    closed_at DATETIME(6) NOT NULL COMMENT '닫은 시각',
    dropped_at DATETIME(6) DEFAULT NULL COMMENT '표를 지운 시각',
    done_by VARCHAR(100) NOT NULL COMMENT '닫은 사람이나 작업',
    PRIMARY KEY (result_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '새 요청이 고를 수 없게 닫은 수납 통계 결과';
