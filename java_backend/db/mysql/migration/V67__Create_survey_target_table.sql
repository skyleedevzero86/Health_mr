-- 설문 대상 표를 만든다
-- 환자 번호나 직원 번호만 담고 이름과 연락처는 담지 않는다
-- 한 설문에 같은 대상은 한 번만 넣는다

CREATE TABLE IF NOT EXISTS survey_target (
    target_id BIGINT NOT NULL AUTO_INCREMENT,
    survey_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    target_ref BIGINT NOT NULL,
    assignee_user_id BIGINT NULL,
    status VARCHAR(10) NOT NULL,
    answered_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (target_id),
    CONSTRAINT uk_survey_target UNIQUE (survey_id, target_ref),
    KEY idx_survey_target_assignee (intt_cd, assignee_user_id, status),
    KEY idx_survey_target_ref (intt_cd, target_ref, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
