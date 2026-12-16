-- =====================================================================================
-- AI 작업 실행 기록 표 만들기
-- 프로젝트: Health_mr
-- 설명: 야간 작업 같은 정기 작업이 한 구간에 한 번만 돌도록 막고 실행 결과를 남긴다
--       서버가 여러 대여도 작업 이름과 구간이 같은 줄은 하나만 생긴다
-- =====================================================================================

-- =====================================================================================
-- 1. AI 작업 실행 기록 표
-- 설명: 먼저 줄을 만든 서버만 작업을 맡는다
--       맡은 서버는 만료 시각 전에 끝내야 한다
--       서버가 멈춰 만료 시각이 지나면 다른 서버가 다시 맡는다
--       실패한 작업도 정한 횟수까지 다시 맡을 수 있다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS ai_job_run (
    run_id        BIGINT        NOT NULL AUTO_INCREMENT COMMENT '실행 기록 번호',
    job_name      VARCHAR(60)   NOT NULL COMMENT '작업 이름',
    window_key    VARCHAR(20)   NOT NULL COMMENT '실행 구간 예 날짜',
    status        VARCHAR(12)   NOT NULL COMMENT 'RUNNING SUCCEEDED FAILED 중 하나',
    owner_token   VARCHAR(36)   NOT NULL COMMENT '작업을 맡은 실행 표시',
    attempt       INT           NOT NULL DEFAULT 1 COMMENT '맡은 횟수',
    lease_until   DATETIME(6)   NOT NULL COMMENT '맡은 상태가 끝나는 시각',
    started_at    DATETIME(6)   NOT NULL COMMENT '시작 시각',
    finished_at   DATETIME(6)   NULL     COMMENT '끝난 시각',
    result_count  INT           NULL     COMMENT '처리 건수',
    error_code    VARCHAR(60)   NULL     COMMENT '실패 분류',
    PRIMARY KEY (run_id),
    UNIQUE KEY uk_ai_job_run_job_window (job_name, window_key)
) COMMENT = 'AI 작업 실행 기록';
