-- =====================================================================================
-- 의료 문서 정보 표 만들기
-- 프로젝트: Health_mr
-- 설명: 스캔 문서와 동의서 같은 파일의 정보를 남기는 표 두 개를 만든다
--       파일 자체는 저장소에 있고 이 표에는 위치와 SHA-256 값과 버전만 둔다
--       환자는 번호로만 연결하고 이름과 주민번호와 연락처는 넣지 않는다
-- =====================================================================================

-- =====================================================================================
-- 1. 문서 표
-- 설명: 문서 하나에 한 줄이다. 최신 버전 번호를 함께 둔다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS medical_documents (
    document_id     BIGINT      NOT NULL AUTO_INCREMENT COMMENT '문서 번호',
    patient_no      BIGINT      NOT NULL COMMENT '환자 번호',
    encounter_id    BIGINT      NULL     COMMENT '진료 번호 선택',
    document_type   VARCHAR(50) NOT NULL COMMENT '문서 종류',
    current_version INT         NOT NULL COMMENT '최신 버전 번호',
    status          VARCHAR(20) NOT NULL COMMENT '상태',
    created_by      BIGINT      NOT NULL COMMENT '올린 사람',
    created_at      DATETIME(6) NOT NULL COMMENT '올린 시각',
    PRIMARY KEY (document_id),
    KEY idx_medical_documents_patient (patient_no)
) COMMENT = '의료 문서';

-- =====================================================================================
-- 2. 문서 버전 표
-- 설명: 파일을 올릴 때마다 한 줄이 늘어난다. 지난 버전은 지우거나 고치지 않는다
--       같은 문서에서 버전 번호가 겹치면 저장되지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS document_versions (
    version_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '버전 기록 번호',
    document_id  BIGINT       NOT NULL COMMENT '문서 번호',
    version_no   INT          NOT NULL COMMENT '버전 번호',
    sha256       CHAR(64)     NOT NULL COMMENT '파일의 SHA-256 값',
    object_key   VARCHAR(300) NOT NULL COMMENT '저장소 안의 파일 위치',
    content_type VARCHAR(100) NOT NULL COMMENT '파일 종류',
    size_bytes   BIGINT       NOT NULL COMMENT '파일 크기',
    uploaded_by  BIGINT       NOT NULL COMMENT '올린 사람',
    uploaded_at  DATETIME(6)  NOT NULL COMMENT '올린 시각',
    PRIMARY KEY (version_id),
    UNIQUE KEY uk_document_version (document_id, version_no),
    UNIQUE KEY uk_document_object_key (object_key),
    CONSTRAINT fk_document_versions_document FOREIGN KEY (document_id) REFERENCES medical_documents (document_id)
) COMMENT = '의료 문서 버전';

-- =====================================================================================
-- 3. 결과 확인
-- =====================================================================================

SELECT table_name, table_comment
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN ('medical_documents', 'document_versions');
