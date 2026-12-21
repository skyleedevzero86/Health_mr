-- =====================================================================================
-- 제증명 수수료 표 만들기 전 점검
-- 프로젝트: Health_mr
-- 설명: V60 을 실행하기 전에 읽기만 하는 점검이다
--       어떤 것도 만들거나 바꾸거나 지우지 않는다
--       1번 결과가 0 이 아니면 V60 을 실행하지 말고 중단한 뒤 보고한다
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
