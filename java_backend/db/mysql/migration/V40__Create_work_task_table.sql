-- =====================================================================================
-- 업무 배정 표 만들기
-- 프로젝트: Health_mr
-- 설명: 직원에게 배정하는 업무를 한 줄씩 담는다
--       제목과 설명에는 환자 이름과 연락처와 주민등록번호를 넣지 않는다
--       열린 업무는 같은 관련 업무로 두 번 만들 수 없다
--       완료하면 열린 업무 키를 비워 같은 관련 업무로 다시 만들 수 있다
--       버전 칸은 동시에 고치는 것을 막는 데 쓴다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS work_task (
    task_id          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '업무 번호',
    intt_cd          VARCHAR(10)   NOT NULL COMMENT '기관 코드',
    task_type        VARCHAR(30)   NOT NULL COMMENT '업무 유형',
    title            VARCHAR(200)  NOT NULL COMMENT '제목',
    description      VARCHAR(1000) NULL COMMENT '설명',
    priority         VARCHAR(10)   NOT NULL COMMENT '우선순위',
    status           VARCHAR(20)   NOT NULL COMMENT '상태',
    assignee_user_id BIGINT        NULL COMMENT '담당 직원 번호',
    department_id    BIGINT        NULL COMMENT '담당 부서 번호',
    ref_type         VARCHAR(30)   NULL COMMENT '관련 업무 종류',
    ref_id           VARCHAR(40)   NULL COMMENT '관련 업무 번호',
    open_ref_key     VARCHAR(120)  NULL COMMENT '열린 업무 키 완료하면 비운다',
    due_at           DATETIME(6)   NULL COMMENT '처리 기한',
    created_by       BIGINT        NOT NULL COMMENT '등록한 직원 번호',
    created_at       DATETIME(6)   NOT NULL COMMENT '등록 시각',
    updated_at       DATETIME(6)   NOT NULL COMMENT '마지막 변경 시각',
    completed_at     DATETIME(6)   NULL COMMENT '완료 시각',
    version          BIGINT        NOT NULL DEFAULT 0 COMMENT '변경 버전',
    PRIMARY KEY (task_id),
    UNIQUE KEY uk_work_task_open_ref (intt_cd, open_ref_key),
    KEY idx_work_task_status (intt_cd, status, priority, due_at),
    KEY idx_work_task_assignee (intt_cd, assignee_user_id, status),
    KEY idx_work_task_department (intt_cd, department_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '업무 배정';
