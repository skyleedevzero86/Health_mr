-- 설문 표를 만든다
-- 설문은 기관에 속하며 환자용과 직원용을 구분한다
-- 상태는 작성 중에서 진행 중을 거쳐 종료로만 바뀐다

CREATE TABLE IF NOT EXISTS survey (
    survey_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    survey_type VARCHAR(10) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(1000) NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (survey_id),
    KEY idx_survey_search (intt_cd, survey_type, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
