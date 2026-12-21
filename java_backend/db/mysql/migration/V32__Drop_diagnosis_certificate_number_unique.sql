-- =====================================================================================
-- 진단서 번호 단독 유일 제약 없애기
-- 프로젝트: Health_mr
-- 설명: 진단서 번호를 기관마다 따로 발급하므로 번호만으로 중복을 막는 제약이 있으면 없앤다
--       서로 다른 기관이 같은 번호를 받을 수 있어야 하기 때문이다
--       제약이 없으면 아무것도 하지 않고 넘어간다 여러 번 실행해도 안전하다
--       번호 단독 제약만 지우고 다른 제약은 건드리지 않는다
--       기관별 제약이 먼저 없으면 아무것도 지우지 않는다 그래서 반드시 앞 번호 파일을 먼저 실행한다
--       실행 전에 사전 검증 파일의 두 번째 결과가 한 줄도 없는지 확인한다
--       실행 뒤에는 인덱스 목록을 조회해 단독 제약이 없어졌는지 확인한다
-- =====================================================================================

-- =====================================================================================
-- 1. 번호 열 하나만으로 된 유일 제약 찾아서 지우기
-- 설명: 열이 번호 하나뿐인 유일 제약만 대상으로 한다
--       기관과 번호를 함께 묶은 제약은 지우지 않는다
-- =====================================================================================

SET @drop_sql = (
    SELECT COALESCE(
        (SELECT CONCAT('ALTER TABLE diagnosis_certificate DROP INDEX `', s.index_name, '`')
         FROM information_schema.statistics s
         WHERE s.table_schema = DATABASE()
           AND s.table_name = 'diagnosis_certificate'
           AND s.non_unique = 0
           AND s.index_name <> 'PRIMARY'
           AND EXISTS (SELECT 1 FROM information_schema.statistics k
                       WHERE k.table_schema = DATABASE()
                         AND k.table_name = 'diagnosis_certificate'
                         AND k.index_name = 'uk_diagnosis_certificate_institution_number')
         GROUP BY s.index_name
         HAVING COUNT(*) = 1 AND MAX(s.column_name) = 'certificate_number'
         LIMIT 1),
        'SELECT 1')
);

PREPARE drop_stmt FROM @drop_sql;
EXECUTE drop_stmt;
DEALLOCATE PREPARE drop_stmt;
