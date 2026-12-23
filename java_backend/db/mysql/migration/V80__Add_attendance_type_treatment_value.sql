-- 근태 종류에 진료를 더한다
-- 이미 저장된 근태 기록은 바뀌지 않는다
-- 여러 번 실행해도 결과가 같다

ALTER TABLE attendance
    MODIFY COLUMN attendance_type ENUM('AWAY', 'CHECK_IN', 'CHECK_OUT', 'EDUCATION', 'FIELD_WORK', 'MEAL', 'TREATMENT') NOT NULL;
