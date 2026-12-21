-- =====================================================================================
-- 교육 과정 표 만들기
-- 프로젝트: Health_mr
-- 설명: 직원이 받아야 하는 교육 과정을 기관마다 따로 담는 표다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS education_course (
    course_id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '교육 과정 번호',
    title              VARCHAR(200) NOT NULL COMMENT '교육 과정 이름',
    mandatory          TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '의무 교육 여부',
    due_date           DATE         NULL COMMENT '이수 기한',
    created_date       DATETIME(6)  NULL COMMENT '만든 시각',
    last_modified_date DATETIME(6)  NULL COMMENT '마지막으로 바꾼 시각',
    intt_cd            VARCHAR(10)  NULL COMMENT '기관 코드',
    PRIMARY KEY (course_id),
    KEY idx_education_course_institution (intt_cd, due_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '교육 과정';
