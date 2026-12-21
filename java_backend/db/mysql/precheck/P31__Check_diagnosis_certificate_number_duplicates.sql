-- =====================================================================================
-- 진단서 번호 중복 사전 검증
-- 프로젝트: Health_mr
-- 설명: 기관별 유일 제약을 더하기 전에 읽기만 하는 확인 문장이다 자료를 바꾸지 않는다
--       각 결과가 한 줄도 없어야 마이그레이션을 실행해도 된다
-- =====================================================================================

-- 1. 같은 기관 안에서 같은 번호가 둘 이상인 줄
SELECT intt_cd, certificate_number, COUNT(*) AS duplicate_count
FROM diagnosis_certificate
WHERE intt_cd IS NOT NULL
GROUP BY intt_cd, certificate_number
HAVING COUNT(*) > 1;

-- 2. 기관 코드가 비어 있는 줄 이 줄은 제약으로 중복을 막지 못하므로 사람이 확인한다
SELECT certificate_id, certificate_number
FROM diagnosis_certificate
WHERE intt_cd IS NULL;

-- 3. 번호 형식이 기존 형식이 아닌 줄
SELECT certificate_id, certificate_number
FROM diagnosis_certificate
WHERE certificate_number NOT REGEXP '^DC-[0-9]{8}-[0-9]{4}$';
