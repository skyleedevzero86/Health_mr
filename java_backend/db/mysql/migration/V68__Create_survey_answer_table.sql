-- 설문 응답 표를 만든다
-- 글로 쓴 응답은 암호문으로 저장한다
-- 한 대상의 같은 문항 같은 선택은 한 번만 저장한다

CREATE TABLE IF NOT EXISTS survey_answer (
    answer_id BIGINT NOT NULL AUTO_INCREMENT,
    target_id BIGINT NOT NULL,
    survey_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    choice_no INT NOT NULL,
    scale_value INT NULL,
    text_value TEXT NULL,
    PRIMARY KEY (answer_id),
    CONSTRAINT uk_survey_answer UNIQUE (target_id, question_id, choice_no),
    KEY idx_survey_answer_survey (intt_cd, survey_id, question_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
