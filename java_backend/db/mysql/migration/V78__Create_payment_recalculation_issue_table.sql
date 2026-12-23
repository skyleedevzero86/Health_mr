-- 다시 계산하지 못한 수납을 남기는 표를 만든다
-- 수납 한 건에 한 줄만 두고 다시 실패하면 같은 줄을 고친다

CREATE TABLE IF NOT EXISTS payment_recalculation_issue (
    issue_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NULL,
    payment_id BIGINT NOT NULL,
    treatment_id BIGINT NOT NULL,
    reason VARCHAR(30) NOT NULL,
    status VARCHAR(10) NOT NULL,
    failure_count INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    resolved_at DATETIME(6) NULL,
    PRIMARY KEY (issue_id),
    CONSTRAINT uk_payment_recalculation_issue_payment UNIQUE (payment_id)
);
