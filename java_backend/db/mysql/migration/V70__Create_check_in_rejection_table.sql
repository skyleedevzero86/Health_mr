-- 의사가 배정을 거절한 기록 표를 만든다
-- 거절한 의사에게 같은 환자를 다시 배정하지 않으려고 남긴다

CREATE TABLE IF NOT EXISTS check_in_rejection (
    rejection_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    check_in_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rejected_at DATETIME(6) NOT NULL,
    PRIMARY KEY (rejection_id),
    CONSTRAINT uk_check_in_rejection UNIQUE (check_in_id, user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
