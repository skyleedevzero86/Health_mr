-- =====================================================================================
-- 의료 문서 기관 채우기 사전 확인
-- 프로젝트: Health_mr
-- 설명: db 의 upgrade 폴더에 있는 up5 document 파일을 실행하기 전에 읽기만 하는 확인 문장이다 자료를 바꾸지 않는다
--       결과를 적어 두었다가 실행 뒤 사후 대조 결과와 맞춰 본다
-- =====================================================================================

-- 1. 전체 문서 수와 상태별 문서 수
SELECT status, COUNT(*) AS document_count
FROM medical_documents
GROUP BY status;

-- 2. 기관이 채워질 문서 수 환자 기관과 진료 기관이 같은 경우
SELECT p.intt_cd, COUNT(*) AS will_assign_count
FROM medical_documents d
    JOIN patient p ON p.patient_no = d.patient_no
    LEFT JOIN treatments t ON t.treatment_id = d.encounter_id
WHERE d.intt_cd IS NULL
  AND d.status = 'ACTIVE'
  AND p.intt_cd IS NOT NULL
  AND (d.encounter_id IS NULL OR t.intt_cd = p.intt_cd)
  AND NOT EXISTS (
      SELECT 1 FROM consent_instances c
      WHERE c.document_id = d.document_id AND c.patient_no <> d.patient_no
  )
GROUP BY p.intt_cd;

-- 3. 환자를 찾을 수 없거나 환자 기관이 비어 있어 격리될 문서
SELECT d.document_id, d.patient_no, d.encounter_id
FROM medical_documents d
    LEFT JOIN patient p ON p.patient_no = d.patient_no
WHERE d.intt_cd IS NULL
  AND d.status = 'ACTIVE'
  AND (p.patient_no IS NULL OR p.intt_cd IS NULL);

-- 4. 진료 기관이 환자 기관과 달라 충돌하는 문서 또는 진료를 찾을 수 없는 문서
SELECT d.document_id, d.patient_no, d.encounter_id, p.intt_cd AS patient_institution, t.intt_cd AS treatment_institution
FROM medical_documents d
    JOIN patient p ON p.patient_no = d.patient_no
    LEFT JOIN treatments t ON t.treatment_id = d.encounter_id
WHERE d.intt_cd IS NULL
  AND d.status = 'ACTIVE'
  AND d.encounter_id IS NOT NULL
  AND (t.treatment_id IS NULL OR t.intt_cd IS NULL OR t.intt_cd <> p.intt_cd);

-- 5. 동의서 환자와 문서 환자가 달라 충돌하는 문서
SELECT d.document_id, d.patient_no AS document_patient, c.patient_no AS consent_patient
FROM medical_documents d
    JOIN consent_instances c ON c.document_id = d.document_id
WHERE c.patient_no <> d.patient_no;
