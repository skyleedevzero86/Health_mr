-- =====================================================================================
-- 전자동의서 양식 표 만들기
-- 프로젝트: Health_mr
-- 설명: 동의서 양식과 개정 버전을 보관한다 한 번 배포한 양식은 고치지 않고 새 버전을 만든다
-- =====================================================================================

-- =====================================================================================
-- 1. 양식 표 만들기
-- 설명: 같은 양식 코드에 버전 번호가 하나씩 늘어난다
--       상태는 초안과 배포와 폐기 세 가지이다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS consent_templates (
    template_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '양식 번호',
    template_code VARCHAR(40)  NOT NULL COMMENT '양식 코드 예 수술 마취 수혈',
    version_no    INT          NOT NULL COMMENT '양식 버전 번호',
    title         VARCHAR(200) NOT NULL COMMENT '양식 제목',
    body_text     TEXT         NOT NULL COMMENT '환자에게 보이는 안내문',
    sections_json TEXT         NOT NULL COMMENT '의사가 채우는 설명 항목 목록',
    checks_json   TEXT         NOT NULL COMMENT '환자가 확인하는 항목 목록',
    status        VARCHAR(20)  NOT NULL COMMENT '초안 배포 폐기',
    created_by    BIGINT       NOT NULL COMMENT '만든 사람 번호',
    created_at    DATETIME(6)  NOT NULL COMMENT '만든 시각',
    published_at  DATETIME(6)  NULL COMMENT '배포한 시각',
    retired_at    DATETIME(6)  NULL COMMENT '폐기한 시각',
    PRIMARY KEY (template_id),
    UNIQUE KEY uk_consent_template_code_version (template_code, version_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '전자동의서 양식';
