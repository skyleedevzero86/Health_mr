-- 병원마다 직원이 함께 쓰는 즐겨찾기 표를 만든다
-- 고른 권한을 가진 직원에게만 보이도록 권한마다 한 줄을 둔다

CREATE TABLE IF NOT EXISTS shared_favorite (
    favorite_id BIGINT NOT NULL AUTO_INCREMENT,
    intt_cd VARCHAR(10) NULL,
    role_type VARCHAR(20) NOT NULL,
    menu_key VARCHAR(50) NOT NULL,
    created_date DATETIME(6) NULL,
    last_modified_date DATETIME(6) NULL,
    PRIMARY KEY (favorite_id),
    CONSTRAINT uk_shared_favorite_menu UNIQUE (intt_cd, role_type, menu_key)
);
