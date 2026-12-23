-- 수납에서 실제로 받은 돈과 돌려준 돈을 한 건씩 남기는 표를 만든다
-- 남긴 기록은 고치거나 지우지 않는다
-- 같은 수납에서 같은 요청 번호는 한 번만 남는다

CREATE TABLE IF NOT EXISTS payment_transaction (
    transaction_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NULL,
    payment_id BIGINT NOT NULL,
    transaction_type VARCHAR(10) NOT NULL,
    amount BIGINT NOT NULL,
    payment_method VARCHAR(20) NULL,
    approval_number VARCHAR(50) NULL,
    request_key VARCHAR(100) NULL,
    actor_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (transaction_id),
    CONSTRAINT uk_payment_transaction_request UNIQUE (payment_id, request_key)
);
