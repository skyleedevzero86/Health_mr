-- =====================================================================================
-- AI 호출 기록 표 만들기
-- 프로젝트: Health_mr
-- 설명: AI 호출 한 번마다 한 줄을 남긴다
--       막힌 호출도 사유와 함께 남긴다
--       보낸 문장과 받은 문장은 남기지 않는다
-- =====================================================================================

-- =====================================================================================
-- 1. AI 호출 기록 표
-- 설명: 비용을 잡아 둔 호출은 RESERVED로 시작해서 정산되면 SETTLED가 된다
--       호출하지 못하고 돌려준 비용은 RELEASED가 된다
--       서버가 멈춰서 오래 RESERVED로 남은 줄은 예상 비용으로 정산한다
--       막힌 호출은 BLOCKED이고 비용이 없다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS ai_call_record (
    call_id          BIGINT         NOT NULL AUTO_INCREMENT COMMENT '호출 기록 번호',
    request_id       VARCHAR(36)    NOT NULL COMMENT '같은 요청을 묶는 번호',
    task_name        VARCHAR(40)    NOT NULL COMMENT '작업 종류',
    source_name      VARCHAR(40)    NULL     COMMENT '입력을 만든 곳',
    provider         VARCHAR(20)    NULL     COMMENT '제공사',
    status           VARCHAR(10)    NOT NULL COMMENT '상태',
    outcome          VARCHAR(40)    NULL     COMMENT '결과 또는 막힌 사유',
    day_key          VARCHAR(10)    NULL     COMMENT '비용을 잡은 날짜 키',
    month_key        VARCHAR(10)    NULL     COMMENT '비용을 잡은 달 키',
    estimated_won    DECIMAL(14,4)  NOT NULL DEFAULT 0 COMMENT '예상 비용',
    actual_won       DECIMAL(14,4)  NULL     COMMENT '실제 비용',
    input_tokens     INT            NULL     COMMENT '입력 토큰 수',
    output_tokens    INT            NULL     COMMENT '출력 토큰 수',
    latency_millis   BIGINT         NULL     COMMENT '걸린 시간',
    created_at       DATETIME(6)    NOT NULL COMMENT '만든 시각',
    settled_at       DATETIME(6)    NULL     COMMENT '정산한 시각',
    PRIMARY KEY (call_id),
    KEY idx_ai_call_record_status_created (status, created_at),
    KEY idx_ai_call_record_created (created_at)
) COMMENT = 'AI 호출 기록';
