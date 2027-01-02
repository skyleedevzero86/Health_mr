-- =============================================================================
-- exchange: 다른 시스템에서 받은 환자 정보를 사람이 확인하는 표
-- -----
-- 목적
-- - HL7 로 받은 환자 이름을 바로 바꾸지 않고 의무기록 직원이 확인한 뒤에만 반영한다
-- - 받은 이름과 생년월일은 암호로 바꾸어 적고 메시지 원문은 남기지 않는다
-- 대상
-- - MySQL
-- 주의
-- - 새 데이터베이스에서 ms8 다음에 한 번만 실행한다
-- - 이미 쓰는 데이터베이스에는 이 파일 대신 up9 를 실행한다
-- - 되돌릴 때는 db rollback mysql 폴더의 down9 를 실행한다
-- =============================================================================

-- ---
-- hl7_patient_change: HL7 로 받은 환자 정보의 확인 기록
-- ---
CREATE TABLE hl7_patient_change (
    change_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '확인 기록 번호',
    message_id BIGINT NOT NULL COMMENT '받은 메시지의 기록 번호',
    intt_cd VARCHAR(10) NOT NULL COMMENT '받은 기관 코드',
    patient_no BIGINT DEFAULT NULL COMMENT '우리가 준 환자 번호로 확인된 값이고 확인하지 못하면 비어 있다',
    sent_at DATETIME(6) DEFAULT NULL COMMENT '보낸 시각이고 순서를 믿을 수 없으면 비어 있다',
    received_name VARCHAR(1000) DEFAULT NULL COMMENT '받은 이름을 암호로 바꾼 값이고 온전한 이름이 아니면 비어 있다',
    received_birth VARCHAR(500) DEFAULT NULL COMMENT '받은 생년월일을 암호로 바꾼 값',
    received_gender VARCHAR(1) DEFAULT NULL COMMENT '받은 성별이고 M 은 남성 F 는 여성 O 는 기타',
    status VARCHAR(12) NOT NULL COMMENT 'PENDING 은 확인 대기 APPLIED 는 반영 REJECTED 는 반영 안 함 UNCHANGED 는 받을 때부터 같음',
    previous_name VARCHAR(1000) DEFAULT NULL COMMENT '반영하기 전 이름을 암호로 바꾼 값',
    reject_reason VARCHAR(200) DEFAULT NULL COMMENT '반영하지 않은 사유',
    created_at DATETIME(6) NOT NULL COMMENT '받은 시각',
    decided_by BIGINT DEFAULT NULL COMMENT '확인한 직원 번호',
    decided_at DATETIME(6) DEFAULT NULL COMMENT '확인한 시각',
    PRIMARY KEY (change_id),
    UNIQUE KEY uk_hl7_patient_change_message (message_id),
    KEY idx_hl7_patient_change_status (intt_cd, status, change_id),
    KEY idx_hl7_patient_change_order (intt_cd, patient_no, sent_at),
    CONSTRAINT fk_hl7_patient_change_message FOREIGN KEY (message_id) REFERENCES hl7_inbound_messages (message_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = 'HL7 로 받은 환자 정보의 확인 기록';
