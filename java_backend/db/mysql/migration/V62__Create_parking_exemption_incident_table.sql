-- =====================================================================================
-- 주차 면제권 이상 처리 기록 표 만들기
-- 프로젝트: Health_mr
-- 설명: 이미 사용한 면제권의 진단서나 수수료가 나중에 취소되거나 환불된 경우를 적는 표이다
--       사용 완료 면제권은 바꾸지 않고 이 표에만 한 줄을 덧붙인다
--       같은 면제권에 같은 종류는 한 번만 적는다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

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
