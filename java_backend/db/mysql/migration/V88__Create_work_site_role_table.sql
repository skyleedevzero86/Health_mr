-- =====================================================================================
-- 업무 사이트를 볼 권한 표 만들기
-- 프로젝트: Health_mr
-- 설명: 사이트마다 어느 권한의 직원에게 보일지 적어 둔다
--       한 사이트를 여러 권한에 보이려면 권한마다 한 줄을 둔다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS work_site_role (
    site_id   BIGINT      NOT NULL COMMENT '사이트 번호',
    role_type VARCHAR(20) NOT NULL COMMENT '볼 수 있는 권한',
    PRIMARY KEY (site_id, role_type),
    CONSTRAINT fk_work_site_role_site FOREIGN KEY (site_id) REFERENCES work_site (site_id)
) COMMENT = '업무 사이트를 볼 권한';
