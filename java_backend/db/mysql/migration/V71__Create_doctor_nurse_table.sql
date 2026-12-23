-- 의사별 담당 간호사 표를 만든다
-- 의사가 자기 업무를 돕는 간호사를 고르면 환자 배정 알림이 그 간호사에게 간다

CREATE TABLE IF NOT EXISTS doctor_nurse (
    doctor_nurse_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NOT NULL,
    doctor_id BIGINT NOT NULL,
    nurse_id BIGINT NOT NULL,
    PRIMARY KEY (doctor_nurse_id),
    CONSTRAINT uk_doctor_nurse UNIQUE (intt_cd, doctor_id, nurse_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
