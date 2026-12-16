-- =====================================================================================
-- HL7 수신 메시지 기록 표 만들기
-- 프로젝트: Health_mr
-- 설명: 받아서 처리한 HL7 메시지의 제어 번호와 내용 해시와 응답을 보관한다 같은 메시지가 다시 오면 처음 응답을 그대로 돌려주기 위해서이다
--       환자 이름 같은 메시지 내용은 저장하지 않는다
-- =====================================================================================

-- =====================================================================================
-- 1. 수신 기록 표 만들기
-- 설명: 보낸 시스템과 보낸 기관과 제어 번호의 조합이 유일해서 같은 보낸 쪽의 같은 번호는 두 번 넣을 수 없다
--       제어 번호는 보내는 쪽이 매기는 순번이라 다른 기관끼리는 같은 번호를 쓸 수 있다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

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
