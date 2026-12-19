-- =====================================================================================
-- 전자동의서 발행 표 만들기
-- 프로젝트: Health_mr
-- 설명: 환자별로 발행한 동의서와 설명 내용과 확정 결과를 보관한다 확정한 동의서는 고치지 않는다
-- =====================================================================================

-- =====================================================================================
-- 1. 발행 표 만들기
-- 설명: 발행할 때 쓴 양식 번호와 버전을 함께 남겨 나중에 양식이 바뀌어도 당시 내용을 알 수 있다
--       정정은 새 줄을 만들고 원래 동의서 번호를 가리킨다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS consent_instances (
    consent_id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '동의서 번호',
    template_id        BIGINT       NOT NULL COMMENT '발행에 쓴 양식 번호',
    template_code      VARCHAR(40)  NOT NULL COMMENT '발행에 쓴 양식 코드',
    template_version   INT          NOT NULL COMMENT '발행에 쓴 양식 버전',
    patient_no         BIGINT       NOT NULL COMMENT '환자 번호',
    treatment_id       BIGINT       NULL COMMENT '진료 번호',
    status             VARCHAR(20)  NOT NULL COMMENT '발행 서명 확정 대체',
    explanation_json   TEXT         NULL COMMENT '의사가 적은 설명 내용',
    explained_by       BIGINT       NULL COMMENT '설명한 의사 번호',
    explained_at       DATETIME(6)  NULL COMMENT '설명한 시각',
    checks_json        TEXT         NULL COMMENT '환자가 확인한 항목 답',
    signer_type        VARCHAR(20)  NULL COMMENT '본인 또는 대리인',
    signer_name        VARCHAR(100) NULL COMMENT '서명한 사람 이름',
    signer_relation    VARCHAR(50)  NULL COMMENT '환자와의 관계',
    signed_by          BIGINT       NULL COMMENT '서명을 받은 직원 번호',
    signed_at          DATETIME(6)  NULL COMMENT '서명한 시각',
    confirmed_by       BIGINT       NULL COMMENT '확정한 의사 번호',
    confirmed_at       DATETIME(6)  NULL COMMENT '확정한 시각',
    document_id        BIGINT       NULL COMMENT '확정 문서 번호',
    pdf_sha256         VARCHAR(64)  NULL COMMENT '확정 문서 해시',
    corrects_consent_id BIGINT      NULL COMMENT '정정 대상 동의서 번호',
    correction_reason  VARCHAR(200) NULL COMMENT '정정 사유',
    issued_by          BIGINT       NOT NULL COMMENT '발행한 사람 번호',
    issued_at          DATETIME(6)  NOT NULL COMMENT '발행한 시각',
    PRIMARY KEY (consent_id),
    KEY idx_consent_instances_patient (patient_no, issued_at),
    KEY idx_consent_instances_corrects (corrects_consent_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '전자동의서 발행';
