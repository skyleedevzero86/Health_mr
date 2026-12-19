-- =====================================================================================
-- 환자 번호 카운터 시작값 넣기
-- 프로젝트: Health_mr
-- 설명: 지금까지 쓴 환자 번호 가운데 가장 큰 값을 찾아 카운터의 시작값으로 넣는다
--       환자 표만 보지 않고 동의서 문서 감사 기록에 남은 번호도 본다 지운 환자의 번호가 남아 있을 수 있기 때문이다
--       이미 값이 있으면 더 큰 경우에만 올리고 절대 내리지 않는다 여러 번 실행해도 안전하다
--       반드시 앱을 내려 등록을 멈춘 상태에서 실행한다
-- =====================================================================================

-- =====================================================================================
-- 1. 시작값 넣기
-- 설명: 감사 기록은 환자 종류이고 번호가 숫자인 줄만 본다
--       임의의 여유 값을 더하지 않는다 확인할 수 있는 번호만 근거로 삼는다
--       최댓값이 한도를 넘으면 한도로 맞춘다 그러면 등록이 멈춰 사람이 확인하게 된다
--       아래에서 바꾼 시각을 값보다 먼저 적어야 한다 MySQL 은 왼쪽부터 바꾸므로 순서가 바뀌면 시각 비교가 새 값과 하게 된다
-- =====================================================================================

INSERT INTO patient_number_counter (counter_name, current_value, updated_at)
SELECT src.counter_name, src.start_value, src.created_at
FROM (
    SELECT 'patient' AS counter_name,
           LEAST(99999999, GREATEST(
               COALESCE((SELECT MAX(patient_no) FROM patient), 0),
               COALESCE((SELECT MAX(patient_no) FROM consent_instances), 0),
               COALESCE((SELECT MAX(patient_no) FROM medical_documents), 0),
               COALESCE((SELECT MAX(CAST(entity_id AS UNSIGNED)) FROM audit_log
                         WHERE entity_type = 'Patient' AND entity_id REGEXP '^[0-9]{1,8}$'), 0)
           )) AS start_value,
           NOW(6) AS created_at
) AS src
ON DUPLICATE KEY UPDATE
    updated_at = IF(src.start_value > patient_number_counter.current_value, src.created_at, patient_number_counter.updated_at),
    current_value = GREATEST(patient_number_counter.current_value, src.start_value);
