-- 객관식 문항의 선택지 표를 만든다
-- 한 문항 안에서 순서는 겹치지 않는다

CREATE TABLE IF NOT EXISTS survey_choice (
    choice_id BIGINT NOT NULL AUTO_INCREMENT,
    question_id BIGINT NOT NULL,
    intt_cd VARCHAR(10) NOT NULL,
    sort_no INT NOT NULL,
    content VARCHAR(200) NOT NULL,
    PRIMARY KEY (choice_id),
    CONSTRAINT uk_survey_choice_order UNIQUE (question_id, sort_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
