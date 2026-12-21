-- =====================================================================================
-- 결제 복구 시도 기록 표 만들기
-- 프로젝트: Health_mr
-- 설명: 진료가 끝났는데 결제가 없어 자동으로 다시 만들다 실패한 기록을 담는 표다
--       진료 하나에 줄이 하나다
--       실패 횟수가 정해진 한도에 닿으면 자동 복구 대상에서 빠지고 사람이 확인한다
--       실패 원인에는 환자 정보를 넣지 않고 오류 종류 이름만 넣는다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS payment_recovery_attempt (
    treatment_id    BIGINT       NOT NULL COMMENT '진료 번호',
    intt_cd         VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    attempts        INT          NOT NULL COMMENT '실패한 횟수',
    last_error_type VARCHAR(200) NULL COMMENT '마지막 실패의 오류 종류',
    last_attempt_at DATETIME(6)  NOT NULL COMMENT '마지막으로 시도한 시각',
    PRIMARY KEY (treatment_id),
    KEY idx_payment_recovery_attempt_institution (intt_cd, attempts)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '결제 복구 시도 기록';
