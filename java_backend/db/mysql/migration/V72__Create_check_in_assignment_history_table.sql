-- 환자 배정과 거절과 다시 배정한 기록 표를 만든다
-- 누가 언제 어느 의사에게 배정했는지 나중에 확인할 수 있게 남긴다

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
