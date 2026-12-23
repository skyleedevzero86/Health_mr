-- 재무 권한 부여 표를 만든다
-- 같은 기관 같은 사용자 같은 권한의 유효한 부여는 하나만 둔다
-- 회수하면 유효 표시를 비워 다시 부여할 수 있게 한다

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
