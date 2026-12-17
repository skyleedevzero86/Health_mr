-- =====================================================================================
-- 암호화 키 확인 표 만들기
-- 프로젝트: Health_mr
-- 설명: 앱이 쓰는 암호화 키와 블라인드 인덱스 키가 이 DB를 만든 키와 같은지 확인하는 행을 둔다
--       행은 한 줄이고 앱이 새 DB에서만 자동으로 만든다
--       기존 개인정보가 있는 DB는 운영자가 설정으로 명시해서 만든다
--       이미 있는 행은 앱이 고치거나 지우지 않는다
--       표가 이미 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS encryption_key_check (
    check_name VARCHAR(50) NOT NULL COMMENT '확인 이름',
    encrypted_label VARCHAR(500) NOT NULL COMMENT '고정 문구를 암호화한 값',
    label_hmac VARCHAR(64) NOT NULL COMMENT '고정 문구의 블라인드 인덱스 값',
    created_at DATETIME(6) NOT NULL COMMENT '만든 시각',
    PRIMARY KEY (check_name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '암호화 키 확인';
