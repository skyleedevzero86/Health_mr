-- =====================================================================================
-- 업무 변경 이력 표 만들기
-- 프로젝트: Health_mr
-- 설명: 업무가 바뀔 때마다 한 줄씩 덧붙이는 이력이다
--       고치거나 지우지 않고 덧붙이기만 한다
--       사유에는 환자 이름과 연락처와 주민등록번호를 넣지 않는다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS work_task_history (
    history_id    BIGINT       NOT NULL AUTO_INCREMENT COMMENT '이력 번호',
    task_id       BIGINT       NOT NULL COMMENT '업무 번호',
    intt_cd       VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    action        VARCHAR(20)  NOT NULL COMMENT '변경 종류',
    from_status   VARCHAR(20)  NULL COMMENT '이전 상태',
    to_status     VARCHAR(20)  NOT NULL COMMENT '변경 뒤 상태',
    from_assignee BIGINT       NULL COMMENT '이전 담당 직원 번호',
    to_assignee   BIGINT       NULL COMMENT '새 담당 직원 번호',
    reason        VARCHAR(200) NULL COMMENT '사유',
    actor_user_id BIGINT       NOT NULL COMMENT '바꾼 직원 번호',
    created_at    DATETIME(6)  NOT NULL COMMENT '변경 시각',
    PRIMARY KEY (history_id),
    KEY idx_work_task_history_task (task_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '업무 변경 이력';
