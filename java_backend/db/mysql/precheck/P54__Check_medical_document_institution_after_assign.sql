-- =====================================================================================
-- 의료 문서 기관 채우기 사후 대조
-- 프로젝트: Health_mr
-- 설명: V54 를 실행한 뒤에 읽기만 하는 확인 문장이다 자료를 바꾸지 않는다
--       P53 결과와 맞춰 본다 문서 전체 수는 같아야 한다
--       기관별 귀속 수와 격리 수를 더하면 실행 전 활성 문서 수와 같아야 한다
-- =====================================================================================

-- 1. 전체 문서 수와 상태별 문서 수
SELECT status, COUNT(*) AS document_count
FROM medical_documents
GROUP BY status;

-- 2. 기관별 귀속 문서 수
SELECT intt_cd, COUNT(*) AS assigned_count
FROM medical_documents
WHERE status = 'ACTIVE'
GROUP BY intt_cd;

-- 3. 격리된 문서 목록 사람이 원인을 확인해 복구하거나 보관한다
SELECT document_id, patient_no, encounter_id, created_at
FROM medical_documents
WHERE status = 'QUARANTINED'
ORDER BY document_id;

-- 4. 활성인데 기관이 비어 있는 문서 한 줄도 없어야 한다
SELECT document_id
FROM medical_documents
WHERE status = 'ACTIVE'
  AND intt_cd IS NULL;

-- 5. 문서 기관과 환자 기관이 다른 문서 한 줄도 없어야 한다
SELECT d.document_id, d.intt_cd AS document_institution, p.intt_cd AS patient_institution
FROM medical_documents d
    JOIN patient p ON p.patient_no = d.patient_no
WHERE d.status = 'ACTIVE'
  AND d.intt_cd <> p.intt_cd;
