-- =====================================================================================
-- 기존 의료 문서 기관 채우기와 격리
-- 프로젝트: Health_mr
-- 설명: 이미 있는 문서의 기관을 환자와 진료와 동의서 기록으로 거슬러 찾아 채운다
--       근거가 하나로 모이는 문서만 그 기관의 것으로 한다
--       근거가 없거나 서로 다른 기관을 가리키면 격리 상태로 바꾼다
--       격리된 문서는 일반 화면과 일반 요청으로는 읽거나 고치거나 내려받을 수 없다
--       실행 전에 P53 사전 확인을 먼저 돌리고 실행 뒤에 P54 사후 대조를 돌린다
--       여러 번 실행해도 이미 정해진 문서는 바꾸지 않는다
-- =====================================================================================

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
