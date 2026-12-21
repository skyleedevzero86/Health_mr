-- =====================================================================================
-- 진단서 번호 카운터 표 만들기
-- 프로젝트: Health_mr
-- 설명: 진단서 번호를 기관과 날짜마다 따로 발급하기 위한 표다
--       번호를 받을 때 해당 줄을 잠그므로 동시에 발급해도 같은 번호가 나가지 않는다
--       서버를 다시 켜도 번호가 처음으로 돌아가지 않는다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

-- =====================================================================================
-- 1. 카운터 표 만들기
-- 설명: 카운터 키는 기관 코드와 날짜를 세로선으로 이은 글자다
--       하루 값은 0부터 99999 까지만 허용한다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS diagnosis_certificate_counter (
    counter_key   VARCHAR(40) NOT NULL COMMENT '기관 코드와 날짜를 이은 카운터 키',
    current_value INT         NOT NULL COMMENT '그날 마지막으로 발급한 순번',
    updated_at    DATETIME(6) NOT NULL COMMENT '마지막으로 값을 바꾼 시각',
    PRIMARY KEY (counter_key),
    CONSTRAINT chk_diagnosis_certificate_counter_range CHECK (current_value BETWEEN 0 AND 99999)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '진단서 번호 발급 카운터';
