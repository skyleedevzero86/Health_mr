-- =====================================================================================
-- 내 일정 표 만들기
-- 프로젝트: Health_mr
-- 설명: 직원이 스스로 적는 개인 일정과 교육 일정과 출장 일정을 담는다
--       적은 사람만 볼 수 있고 병원마다 따로 담는다
--       휴진과 진료 예약은 이미 다른 표에 있으므로 여기에 담지 않는다
--       여기에 적어도 출근이나 퇴근 같은 근태는 바뀌지 않는다
--       취소한 일정은 지우지 않고 취소한 때를 적어 둔다
--       이미 표가 있으면 아무것도 하지 않는다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS work_schedule (
    schedule_id        BIGINT       NOT NULL AUTO_INCREMENT COMMENT '일정 번호',
    intt_cd            VARCHAR(10)  NOT NULL COMMENT '병원 코드',
    user_id            BIGINT       NOT NULL COMMENT '일정을 적은 직원 번호',
    schedule_type      VARCHAR(20)  NOT NULL COMMENT '개인과 교육과 출장 구분',
    title              VARCHAR(100) NOT NULL COMMENT '제목',
    place              VARCHAR(100) NULL COMMENT '장소',
    memo               VARCHAR(500) NULL COMMENT '메모',
    start_at           DATETIME(6)  NOT NULL COMMENT '시작하는 때',
    end_at             DATETIME(6)  NOT NULL COMMENT '끝나는 때',
    cancelled_at       DATETIME(6)  NULL COMMENT '취소한 때',
    created_date       DATETIME(6)  NULL COMMENT '등록한 때',
    last_modified_date DATETIME(6)  NULL COMMENT '마지막으로 바꾼 때',
    PRIMARY KEY (schedule_id),
    KEY idx_work_schedule_owner (intt_cd, user_id, start_at)
) COMMENT = '내 일정';
