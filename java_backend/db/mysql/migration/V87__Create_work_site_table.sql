-- =====================================================================================
-- 업무 사이트 표 만들기
-- 프로젝트: Health_mr
-- 설명: 업무에 도움이 되는 사이트의 이름과 주소를 병원마다 적어 둔다
--       등록한 사이트는 그 병원의 즐겨찾기에 나온다
--       예전 즐겨찾기 표와 그 안의 자료는 건드리지 않는다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS work_site (
    site_id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '사이트 번호',
    intt_cd            VARCHAR(10)  NOT NULL COMMENT '병원 코드',
    site_name          VARCHAR(50)  NOT NULL COMMENT '화면에 보이는 이름',
    site_url           VARCHAR(500) NOT NULL COMMENT '사이트 주소',
    created_date       DATETIME(6)  NULL COMMENT '등록한 때',
    last_modified_date DATETIME(6)  NULL COMMENT '마지막으로 바꾼 때',
    PRIMARY KEY (site_id),
    KEY idx_work_site_institution (intt_cd, site_id)
) COMMENT = '업무 사이트';
