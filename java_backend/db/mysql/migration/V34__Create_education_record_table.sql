-- =====================================================================================
-- 교육 이수 기록 표 만들기
-- 프로젝트: Health_mr
-- 설명: 직원이 낸 교육 이수 기록과 관리자의 확인 결과를 담는 표다
--       한 직원은 한 과정에 기록을 하나만 가진다
--       상태는 제출 확인 반려 중 하나다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS education_record (
    record_id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '이수 기록 번호',
    course_id          BIGINT       NOT NULL COMMENT '교육 과정 번호',
    user_id            BIGINT       NOT NULL COMMENT '제출한 직원 번호',
    completed_date     DATE         NOT NULL COMMENT '이수한 날짜',
    content            VARCHAR(1000) NULL COMMENT '이수 내용',
    status             VARCHAR(20)  NOT NULL COMMENT '제출 확인 반려 상태',
    reviewer_id        BIGINT       NULL COMMENT '확인한 사람 번호',
    reviewed_at        DATETIME(6)  NULL COMMENT '확인한 시각',
    reject_reason      VARCHAR(500) NULL COMMENT '반려 사유',
    created_date       DATETIME(6)  NULL COMMENT '만든 시각',
    last_modified_date DATETIME(6)  NULL COMMENT '마지막으로 바꾼 시각',
    intt_cd            VARCHAR(10)  NULL COMMENT '기관 코드',
    PRIMARY KEY (record_id),
    UNIQUE KEY uk_education_record_course_user (course_id, user_id),
    KEY idx_education_record_institution_status (intt_cd, status),
    CONSTRAINT fk_education_record_course FOREIGN KEY (course_id) REFERENCES education_course (course_id),
    CONSTRAINT chk_education_record_status CHECK (status IN ('SUBMITTED', 'CONFIRMED', 'REJECTED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '교육 이수 기록';
