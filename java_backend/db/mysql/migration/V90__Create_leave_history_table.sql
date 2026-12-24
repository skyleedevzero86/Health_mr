-- =====================================================================================
-- 휴진 처리 이력 표 만들기
-- 프로젝트: Health_mr
-- 설명: 휴진을 승인하거나 거절하거나 승인을 취소할 때마다 한 줄씩 쌓는다
--       누가 언제 처리했는지와 취소한 까닭을 남긴다
--       한 번 적은 줄은 고치거나 지우지 않는다
--       이 표를 만들기 전에 처리한 휴진은 감사 기록에서만 볼 수 있다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS leave_history (
    history_id  BIGINT       NOT NULL AUTO_INCREMENT COMMENT '이력 번호',
    intt_cd     VARCHAR(10)  NOT NULL COMMENT '병원 코드',
    leave_id    BIGINT       NOT NULL COMMENT '휴진 번호',
    action      VARCHAR(20)  NOT NULL COMMENT '승인과 거절과 취소 구분',
    actor_id    BIGINT       NOT NULL COMMENT '처리한 직원 번호',
    reason      VARCHAR(200) NULL COMMENT '취소한 까닭',
    occurred_at DATETIME(6)  NOT NULL COMMENT '처리한 때',
    PRIMARY KEY (history_id),
    KEY idx_leave_history_leave (leave_id)
) COMMENT = '휴진 처리 이력';
