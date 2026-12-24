-- =============================================================================
-- document: 기존 의료 문서 자료 이관
-- -----
-- 목적
-- - 기관이 비어 있는 의료 문서에 기관을 채우고 근거가 없는 문서는 격리한다
-- 대상
-- - MySQL
-- 주의
-- - up1 rename 부터 up6 survey 까지 번호 순서로 실행한다
-- - 오류가 나면 바로 멈추고 원인을 고친 뒤 멈춘 파일부터 다시 실행한다
-- - 새 데이터베이스에는 실행하지 않는다 새 데이터베이스는 ms 묶음을 쓴다
-- - 실행하기 전에 데이터베이스를 백업하고 서버를 멈춘다
-- - 실행 전에 db 의 mysql 의 precheck 폴더의 의료 문서 사전 확인을 돌리고 실행 뒤에 사후 대조를 돌린다
-- =============================================================================

-- ---
-- expand_document_status_column: 의료 문서 상태 칸이 격리 상태를 받게 넓히기
-- 예전에 만든 상태 칸은 사용 상태만 받아서 격리 상태를 넣으면 실패한다
-- 격리 상태를 받지 못하는 칸만 넓힌다 이미 받을 수 있으면 넘어간다 자료는 바뀌지 않는다
-- ---
SET @narrow_status = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'medical_documents'
      AND column_name = 'status'
      AND data_type = 'enum'
      AND column_type NOT LIKE '%QUARANTINED%'
);

SET @widen_status = IF(
    @narrow_status = 1,
    'ALTER TABLE medical_documents MODIFY COLUMN status VARCHAR(20) NOT NULL COMMENT ''상태''',
    'SELECT 1'
);

PREPARE widen_status_statement FROM @widen_status;
EXECUTE widen_status_statement;
DEALLOCATE PREPARE widen_status_statement;

-- ---
-- assign_medical_document_institution: 기존 의료 문서 기관 채우기와 격리
-- 이미 있는 문서의 기관을 환자와 진료와 동의서 기록으로 거슬러 찾아 채운다
-- 근거가 하나로 모이는 문서만 그 기관의 것으로 한다
-- 근거가 없거나 서로 다른 기관을 가리키면 격리 상태로 바꾼다
-- 격리된 문서는 일반 화면과 일반 요청으로는 읽거나 고치거나 내려받을 수 없다
-- 실행 전에 사전 확인을 먼저 돌리고 실행 뒤에 사후 대조를 돌린다
-- 여러 번 실행해도 이미 정해진 문서는 바꾸지 않는다
-- ---
-- 1. 환자 기관과 진료 기관이 같고 동의서 환자도 같은 문서에 기관을 채운다
UPDATE medical_documents d
    JOIN patient p ON p.patient_no = d.patient_no
    LEFT JOIN treatments t ON t.treatment_id = d.encounter_id
SET d.intt_cd = p.intt_cd
WHERE d.intt_cd IS NULL
  AND d.status = 'ACTIVE'
  AND p.intt_cd IS NOT NULL
  AND (d.encounter_id IS NULL OR t.intt_cd = p.intt_cd)
  AND NOT EXISTS (
      SELECT 1
      FROM consent_instances c
      WHERE c.document_id = d.document_id
        AND c.patient_no <> d.patient_no
  );

-- 2. 기관이 정해지지 않은 문서는 모두 격리한다
UPDATE medical_documents
SET status = 'QUARANTINED'
WHERE intt_cd IS NULL
  AND status = 'ACTIVE';
