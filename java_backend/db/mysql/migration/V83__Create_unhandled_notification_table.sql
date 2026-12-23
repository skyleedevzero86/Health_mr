-- 받을 직원이 없거나 보내지 못한 업무 알림을 남기는 표를 만든다
-- 시스템 관리자가 운영 화면에서 보고 처리한다
-- 환자 이름과 연락처와 주민등록번호는 넣지 않고 업무 번호만 넣는다
-- 같은 병원의 같은 알림은 한 번만 남긴다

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
