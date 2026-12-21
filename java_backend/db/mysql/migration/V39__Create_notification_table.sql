-- =====================================================================================
-- 업무 알림 표 만들기
-- 프로젝트: Health_mr
-- 설명: 예약 변경 진료실 호출 결제 복구 실패 같은 업무 알림을 받는 사람마다 한 줄씩 담는다
--       알림 내용에는 환자 이름과 연락처와 주민등록번호를 넣지 않고 번호와 종류만 넣는다
--       같은 사람에게 같은 중복 방지 키로는 한 번만 들어간다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS notification (
    notification_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '알림 번호',
    intt_cd           VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    recipient_user_id BIGINT       NOT NULL COMMENT '받는 직원 번호',
    notification_type VARCHAR(40)  NOT NULL COMMENT '알림 종류',
    title             VARCHAR(200) NOT NULL COMMENT '제목',
    body              VARCHAR(500) NULL COMMENT '내용',
    ref_type          VARCHAR(40)  NULL COMMENT '관련 업무 종류',
    ref_id            VARCHAR(40)  NULL COMMENT '관련 업무 번호',
    dedupe_key        VARCHAR(100) NOT NULL COMMENT '중복 방지 키',
    created_at        DATETIME(6)  NOT NULL COMMENT '만든 시각',
    read_at           DATETIME(6)  NULL COMMENT '읽은 시각',
    PRIMARY KEY (notification_id),
    UNIQUE KEY uk_notification_recipient_dedupe (recipient_user_id, dedupe_key),
    KEY idx_notification_recipient (intt_cd, recipient_user_id, read_at, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '업무 알림';
