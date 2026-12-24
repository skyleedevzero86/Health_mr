-- =====================================================================================
-- 의료 문서 기관 채우기 사후 대조
-- 프로젝트: Health_mr
-- 설명: db 의 upgrade 폴더에 있는 up5 document 파일을 실행한 뒤에 읽기만 하는 확인 문장이다 자료를 바꾸지 않는다
--       사전 확인 결과와 맞춰 본다 문서 전체 수는 같아야 한다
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

-- 5. 문서 기관과 환자 기관이 다르거나 환자를 찾을 수 없는 문서 한 줄도 없어야 한다
SELECT d.document_id, d.intt_cd AS document_institution, p.intt_cd AS patient_institution,
       CASE WHEN p.patient_no IS NULL THEN '환자 없음'
            WHEN p.intt_cd IS NULL THEN '환자 기관 비어 있음'
            ELSE '환자 기관 다름' END AS reason
FROM medical_documents d
    LEFT JOIN patient p ON p.patient_no = d.patient_no
WHERE d.status = 'ACTIVE'
  AND NOT (CONVERT(d.intt_cd USING utf8mb4) COLLATE utf8mb4_unicode_ci
           <=> CONVERT(p.intt_cd USING utf8mb4) COLLATE utf8mb4_unicode_ci)
ORDER BY d.document_id;

-- 6. 진료를 적은 문서인데 진료를 찾을 수 없거나 진료 기관이 다른 문서 한 줄도 없어야 한다
SELECT d.document_id, d.encounter_id, d.intt_cd AS document_institution, t.intt_cd AS treatment_institution,
       CASE WHEN t.treatment_id IS NULL THEN '진료 없음'
            WHEN t.intt_cd IS NULL THEN '진료 기관 비어 있음'
            ELSE '진료 기관 다름' END AS reason
FROM medical_documents d
    LEFT JOIN treatments t ON t.treatment_id = d.encounter_id
WHERE d.status = 'ACTIVE'
  AND d.encounter_id IS NOT NULL
  AND NOT (CONVERT(d.intt_cd USING utf8mb4) COLLATE utf8mb4_unicode_ci
           <=> CONVERT(t.intt_cd USING utf8mb4) COLLATE utf8mb4_unicode_ci)
ORDER BY d.document_id;

-- 7. 문서 환자와 진료 환자가 다르거나 진료 환자를 알 수 없는 문서 한 줄도 없어야 한다
SELECT d.document_id, d.encounter_id, d.patient_no AS document_patient,
       t.patient_no AS treatment_patient, c.patient_no AS check_in_patient
FROM medical_documents d
    JOIN treatments t ON t.treatment_id = d.encounter_id
    LEFT JOIN check_in c ON c.check_in_id = t.check_in_id
WHERE d.status = 'ACTIVE'
  AND (NOT (d.patient_no <=> COALESCE(t.patient_no, c.patient_no)) OR c.patient_no <> d.patient_no)
ORDER BY d.document_id;

-- 8. 문서 환자와 동의서 환자가 다른 문서 한 줄도 없어야 한다
SELECT d.document_id, d.patient_no AS document_patient, c.patient_no AS consent_patient
FROM medical_documents d
    JOIN consent_instances c ON c.document_id = d.document_id
WHERE d.status = 'ACTIVE'
  AND NOT (d.patient_no <=> c.patient_no)
ORDER BY d.document_id;

-- 9. 동의서에 적힌 진료를 찾을 수 없거나 진료의 기관이나 환자가 문서와 다른 문서 한 줄도 없어야 한다
SELECT d.document_id, c.treatment_id, d.intt_cd AS document_institution, t.intt_cd AS treatment_institution,
       CASE WHEN t.treatment_id IS NULL THEN '진료 없음'
            WHEN t.intt_cd IS NULL THEN '진료 기관 비어 있음'
            WHEN NOT (CONVERT(d.intt_cd USING utf8mb4) COLLATE utf8mb4_unicode_ci
                      <=> CONVERT(t.intt_cd USING utf8mb4) COLLATE utf8mb4_unicode_ci) THEN '진료 기관 다름'
            WHEN COALESCE(t.patient_no, v.patient_no) IS NULL THEN '진료 환자 알 수 없음'
            ELSE '진료 환자 다름' END AS reason
FROM medical_documents d
    JOIN consent_instances c ON c.document_id = d.document_id
    LEFT JOIN treatments t ON t.treatment_id = c.treatment_id
    LEFT JOIN check_in v ON v.check_in_id = t.check_in_id
WHERE d.status = 'ACTIVE'
  AND c.treatment_id IS NOT NULL
  AND (NOT (CONVERT(d.intt_cd USING utf8mb4) COLLATE utf8mb4_unicode_ci
            <=> CONVERT(t.intt_cd USING utf8mb4) COLLATE utf8mb4_unicode_ci)
       OR NOT (d.patient_no <=> COALESCE(t.patient_no, v.patient_no))
       OR v.patient_no <> d.patient_no)
ORDER BY d.document_id;
