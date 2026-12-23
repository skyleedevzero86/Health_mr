-- 재무 권한 거부 기록 표를 만든다
-- 같은 날 같은 거부는 한 줄에 모아 횟수와 처음 시각과 마지막 시각을 남긴다
-- 개인정보와 인증 정보 원문은 저장하지 않는다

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
