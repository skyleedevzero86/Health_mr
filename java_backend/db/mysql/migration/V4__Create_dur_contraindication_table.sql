-- =====================================================================================
-- 병용금기 표 만들기
-- 프로젝트: Health_mr
-- 설명: 같이 처방하면 안 되는 약 두 개의 쌍을 한 줄씩 담는 표를 만든다
--       한국의약품안전관리원이 공개한 병용금기 파일을 가져와서 채운다
--       이 표에는 약품 정보만 있고 환자 정보는 없다
-- =====================================================================================

-- =====================================================================================
-- 1. 병용금기 표
-- 설명: 약 A와 약 B가 한 쌍이다. 제품코드는 9자리로 맞춰서 넣는다
--       원본이 8자리면 앞에 0을 붙여 저장하고 원래 값은 따로 남긴다
--       같은 쌍이 A와 B 순서를 바꿔서 한 번 더 들어올 수 있어서 쌍에는 유일 조건을 걸지 않는다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS dur_contraindication (
    dur_id             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '병용금기 번호',
    product_code_a     VARCHAR(9)    NOT NULL COMMENT '약 A 제품코드 9자리로 맞춘 값',
    product_code_b     VARCHAR(9)    NOT NULL COMMENT '약 B 제품코드 9자리로 맞춘 값',
    product_code_a_raw VARCHAR(20)   NOT NULL COMMENT '약 A 제품코드 원본 값',
    product_code_b_raw VARCHAR(20)   NOT NULL COMMENT '약 B 제품코드 원본 값',
    product_name_a     VARCHAR(200)  NULL     COMMENT '약 A 제품명',
    product_name_b     VARCHAR(200)  NULL     COMMENT '약 B 제품명',
    notice_no          VARCHAR(20)   NULL     COMMENT '고시 번호',
    applied_date       DATE          NULL     COMMENT '고시 적용일',
    reason             VARCHAR(500)  NULL     COMMENT '금기 사유',
    PRIMARY KEY (dur_id),
    KEY idx_dur_contraindication_a_b (product_code_a, product_code_b),
    KEY idx_dur_contraindication_b (product_code_b)
) COMMENT = '병용금기 약품 쌍';
