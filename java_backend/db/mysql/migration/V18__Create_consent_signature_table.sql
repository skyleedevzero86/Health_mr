-- =====================================================================================
-- 전자동의서 서명 이미지 표 만들기
-- 프로젝트: Health_mr
-- 설명: 환자 서명 이미지와 해시를 동의서와 따로 보관한다 동의서 한 건에 서명은 한 번만 들어간다
-- =====================================================================================

-- =====================================================================================
-- 1. 서명 표 만들기
-- 설명: 동의서 번호가 유일해서 같은 동의서에 서명을 두 번 넣을 수 없다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS consent_signatures (
    signature_id BIGINT      NOT NULL AUTO_INCREMENT COMMENT '서명 번호',
    consent_id   BIGINT      NOT NULL COMMENT '동의서 번호',
    image_png    MEDIUMBLOB  NOT NULL COMMENT '서명 이미지',
    image_sha256 VARCHAR(64) NOT NULL COMMENT '서명 이미지 해시',
    created_at   DATETIME(6) NOT NULL COMMENT '저장한 시각',
    PRIMARY KEY (signature_id),
    UNIQUE KEY uk_consent_signatures_consent (consent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '전자동의서 서명';
