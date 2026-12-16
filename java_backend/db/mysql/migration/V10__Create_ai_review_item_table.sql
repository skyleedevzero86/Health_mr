-- =====================================================================================
-- 데이터 점검 결과 표 만들기
-- 프로젝트: Health_mr
-- 설명: 야간 데이터 점검에서 찾은 항목을 관리자가 확인하도록 쌓는다
--       승인이나 반려는 기록만 남기고 원래 진료 수납 접수 자료는 바꾸지 않는다
--       환자 이름 같은 개인정보는 넣지 않고 대상 번호만 넣는다
-- =====================================================================================

-- =====================================================================================
-- 1. 데이터 점검 결과 표
-- 설명: 같은 규칙과 같은 대상은 한 줄만 생긴다
--       작업이 다시 돌아도 줄이 늘지 않는다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS ai_review_item (
    item_id        BIGINT        NOT NULL AUTO_INCREMENT COMMENT '점검 결과 번호',
    rule_code      VARCHAR(60)   NOT NULL COMMENT '점검 규칙 이름',
    target_type    VARCHAR(30)   NOT NULL COMMENT '대상 종류',
    target_id      BIGINT        NOT NULL COMMENT '대상 번호',
    detail         VARCHAR(200)  NULL     COMMENT '찾은 내용 설명',
    status         VARCHAR(10)   NOT NULL COMMENT 'PENDING APPROVED REJECTED 중 하나',
    detected_window VARCHAR(20)  NOT NULL COMMENT '처음 찾은 작업 구간',
    decided_by     BIGINT        NULL     COMMENT '판단한 관리자 번호',
    decided_at     DATETIME(6)   NULL     COMMENT '판단한 시각',
    decision_note  VARCHAR(200)  NULL     COMMENT '판단 메모',
    created_at     DATETIME(6)   NOT NULL COMMENT '만든 시각',
    PRIMARY KEY (item_id),
    UNIQUE KEY uk_ai_review_item_rule_target (rule_code, target_type, target_id),
    KEY idx_ai_review_item_status (status, created_at)
) COMMENT = '데이터 점검 결과';
