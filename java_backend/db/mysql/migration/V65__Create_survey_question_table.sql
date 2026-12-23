-- 설문 문항 표를 만든다
-- 한 설문 안에서 순서는 겹치지 않는다

CREATE TABLE IF NOT EXISTS survey_question (
    question_id BIGINT NOT NULL AUTO_INCREMENT,
    survey_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    sort_no INT NOT NULL,
    question_type VARCHAR(10) NOT NULL,
    content VARCHAR(500) NOT NULL,
    required BOOLEAN NOT NULL,
    PRIMARY KEY (question_id),
    CONSTRAINT uk_survey_question_order UNIQUE (survey_id, sort_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
