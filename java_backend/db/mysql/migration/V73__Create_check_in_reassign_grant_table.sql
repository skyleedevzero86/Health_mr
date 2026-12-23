-- 환자 다시 배정 권한 표를 만든다
-- 관리자 역할만으로는 다시 배정할 수 없고 기관별로 따로 부여한 사람만 할 수 있다
-- 회수하면 유효 표시를 비워 같은 사람에게 다시 부여할 수 있게 한다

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
