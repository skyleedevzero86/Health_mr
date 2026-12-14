-- =====================================================================================
-- 약품 코드 연결 표 만들기
-- 프로젝트: Health_mr
-- 설명: 처방에 쓰는 품목기준코드와 병용금기 파일의 제품코드를 이어 주는 표를 만든다
--       건강보험심사평가원의 약가마스터 의약품표준코드 파일을 가져와서 채운다
--       이 표에는 약품 정보만 있고 환자 정보는 없다
-- =====================================================================================

-- =====================================================================================
-- 1. 약품 코드 연결 표
-- 설명: 품목기준코드 하나에 제품코드가 여러 개 이어질 수 있다
--       같은 두 코드의 쌍은 한 번만 저장한다
--       취소된 약품도 지난 처방을 찾을 수 있게 남기고 취소 여부만 표시한다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS drug_code_mapping (
    mapping_id   BIGINT     NOT NULL AUTO_INCREMENT COMMENT '연결 번호',
    item_seq     VARCHAR(9) NOT NULL COMMENT '품목기준코드',
    product_code VARCHAR(9) NOT NULL COMMENT '제품코드',
    cancelled    TINYINT(1) NOT NULL DEFAULT 0 COMMENT '취소된 약품 여부',
    PRIMARY KEY (mapping_id),
    UNIQUE KEY uk_drug_code_mapping_pair (item_seq, product_code),
    KEY idx_drug_code_mapping_product (product_code)
) COMMENT = '품목기준코드와 제품코드 연결';
