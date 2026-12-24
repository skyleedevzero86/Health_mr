-- =====================================================================================
-- 토큰 폐기 기록 표 만들기
-- 프로젝트: Health_mr
-- 설명: 로그아웃하거나 정지한 로그인을 다시 쓰지 못하게 적어 둔다
--       요청이 올 때마다 이 표를 보고 거절할지 정한다
--       토큰 내용은 적지 않고 로그인마다 새로 만든 번호만 적는다
--       기한이 지난 줄은 매일 새벽에 지운다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS token_revocation (
    revocation_key  VARCHAR(40) NOT NULL COMMENT 'S 로 시작하면 로그인 번호 U 로 시작하면 직원 번호',
    user_id         BIGINT      NOT NULL COMMENT '직원 번호',
    revoked_at_ms   BIGINT      NOT NULL COMMENT '폐기한 시각 1970년부터 센 밀리초',
    expires_at_ms   BIGINT      NOT NULL COMMENT '이 줄을 지워도 되는 시각 1970년부터 센 밀리초',
    PRIMARY KEY (revocation_key),
    KEY idx_token_revocation_expires (expires_at_ms)
) COMMENT = '토큰 폐기 기록';
