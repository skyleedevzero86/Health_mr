-- =====================================================================================
-- 제증명 수수료 표 만들기 전 점검
-- 프로젝트: Health_mr
-- 설명: db 의 upgrade 폴더에 있는 up4 extend 파일을 실행하기 전에 읽기만 하는 점검이다
--       어떤 것도 만들거나 바꾸거나 지우지 않는다
--       1번 결과가 0 이 아니면 up4 extend 파일을 실행하지 말고 중단한 뒤 보고한다
--       5번 결과가 0 이 아니면 색인이 빠진 표가 있으므로 중단한 뒤 보고한다
--       이전 형태의 표가 있으면 임의로 지우거나 바꾸지 않는다
-- =====================================================================================

-- 1. 제증명 수수료 표가 이미 있는지 확인
SELECT COUNT(*) AS certificate_fee_table_count
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name = 'certificate_fee';

-- 2. 이미 있다면 유효 청구 키 열과 유일 키가 있는지 확인
SELECT column_name
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'certificate_fee'
  AND column_name IN ('active_key', 'approval_key', 'refund_required');

SELECT index_name, non_unique, column_name
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'certificate_fee'
ORDER BY index_name, seq_in_index;

-- 3. 마이그레이션 이력 표가 있는지 확인
SELECT table_name
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN ('flyway_schema_history', 'schema_version');

-- 4. 주차 면제권 표와 이상 기록 표가 이미 있는지 확인
SELECT table_name
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN ('parking_exemption_pass', 'parking_exemption_incident');

-- 5. 표가 이미 있을 때 색인이 빠졌거나 다른지 확인
--    이미 있는 표에는 표 만들기가 건너뛰므로 색인이 새로 생기지 않는다
--    5번 첫 결과가 0 이 아니면 색인이 빠진 표가 있다는 뜻이므로 up4 extend 파일을 실행하지 말고 중단한 뒤 보고한다
--    표가 하나도 없으면 0 이 나온다
SELECT COUNT(*) AS index_check_failure_count
FROM (
        SELECT 'certificate_fee' AS table_name, 'uk_certificate_fee_active' AS index_name, 'active_key' AS column_list
        UNION ALL SELECT 'certificate_fee' AS table_name, 'uk_certificate_fee_approval' AS index_name, 'approval_key' AS column_list
        UNION ALL SELECT 'certificate_fee' AS table_name, 'idx_certificate_fee_certificate' AS index_name, 'intt_cd,doc_type,certificate_id' AS column_list
        UNION ALL SELECT 'certificate_fee' AS table_name, 'idx_certificate_fee_patient' AS index_name, 'intt_cd,patient_no' AS column_list
        UNION ALL SELECT 'certificate_fee' AS table_name, 'idx_certificate_fee_refund' AS index_name, 'intt_cd,status,refund_required' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'uk_pass_source_once' AS index_name, 'source_once_key' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'uk_pass_patient_day' AS index_name, 'active_patient_day_key' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'uk_pass_vehicle_day' AS index_name, 'active_vehicle_day_key' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'idx_pass_institution_date' AS index_name, 'intt_cd,pass_date,pass_id' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'idx_pass_certificate' AS index_name, 'intt_cd,certificate_id' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'idx_pass_status_closed' AS index_name, 'status,closed_at' AS column_list
        UNION ALL SELECT 'parking_exemption_incident' AS table_name, 'uk_parking_incident_pass_type' AS index_name, 'pass_id,incident_type' AS column_list
        UNION ALL SELECT 'parking_exemption_incident' AS table_name, 'idx_parking_incident_institution' AS index_name, 'intt_cd,created_at' AS column_list
     ) expected
LEFT JOIN (
        SELECT table_name, index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS column_list
        FROM information_schema.statistics
        WHERE table_schema = DATABASE()
        GROUP BY table_name, index_name
     ) actual
       ON actual.table_name = expected.table_name
      AND actual.index_name = expected.index_name
WHERE EXISTS (
        SELECT 1 FROM information_schema.tables t
        WHERE t.table_schema = DATABASE() AND t.table_name = expected.table_name)
  AND (actual.index_name IS NULL OR actual.column_list <> expected.column_list);

-- 6. 빠졌거나 다른 색인의 이름과 기대한 컬럼 순서와 실제 컬럼 순서
SELECT expected.table_name AS index_check_failed_table,
       expected.index_name AS index_check_failed_name,
       expected.column_list AS expected_columns,
       actual.column_list AS actual_columns
FROM (
        SELECT 'certificate_fee' AS table_name, 'uk_certificate_fee_active' AS index_name, 'active_key' AS column_list
        UNION ALL SELECT 'certificate_fee' AS table_name, 'uk_certificate_fee_approval' AS index_name, 'approval_key' AS column_list
        UNION ALL SELECT 'certificate_fee' AS table_name, 'idx_certificate_fee_certificate' AS index_name, 'intt_cd,doc_type,certificate_id' AS column_list
        UNION ALL SELECT 'certificate_fee' AS table_name, 'idx_certificate_fee_patient' AS index_name, 'intt_cd,patient_no' AS column_list
        UNION ALL SELECT 'certificate_fee' AS table_name, 'idx_certificate_fee_refund' AS index_name, 'intt_cd,status,refund_required' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'uk_pass_source_once' AS index_name, 'source_once_key' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'uk_pass_patient_day' AS index_name, 'active_patient_day_key' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'uk_pass_vehicle_day' AS index_name, 'active_vehicle_day_key' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'idx_pass_institution_date' AS index_name, 'intt_cd,pass_date,pass_id' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'idx_pass_certificate' AS index_name, 'intt_cd,certificate_id' AS column_list
        UNION ALL SELECT 'parking_exemption_pass' AS table_name, 'idx_pass_status_closed' AS index_name, 'status,closed_at' AS column_list
        UNION ALL SELECT 'parking_exemption_incident' AS table_name, 'uk_parking_incident_pass_type' AS index_name, 'pass_id,incident_type' AS column_list
        UNION ALL SELECT 'parking_exemption_incident' AS table_name, 'idx_parking_incident_institution' AS index_name, 'intt_cd,created_at' AS column_list
     ) expected
LEFT JOIN (
        SELECT table_name, index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS column_list
        FROM information_schema.statistics
        WHERE table_schema = DATABASE()
        GROUP BY table_name, index_name
     ) actual
       ON actual.table_name = expected.table_name
      AND actual.index_name = expected.index_name
WHERE EXISTS (
        SELECT 1 FROM information_schema.tables t
        WHERE t.table_schema = DATABASE() AND t.table_name = expected.table_name)
  AND (actual.index_name IS NULL OR actual.column_list <> expected.column_list)
ORDER BY expected.table_name, expected.index_name;
