-- =====================================================================================
-- 제증명 수수료 표 만들기
-- 프로젝트: Health_mr
-- 설명: 진단서 같은 제증명을 발급할 때 받는 수수료를 한 건씩 적는 표이다
--       진료비 수납 표와는 따로 둔다
--       청구 금액과 정책 버전은 청구한 때의 값을 그대로 남겨 나중에 정책이 바뀌어도 변하지 않는다
--       수납 기록은 직원이 입력한 값이며 외부 결제 시스템에서 확인한 것이 아니다
--       환불이 필요한 건은 환불 필요 표시만 하고 실제 환불 전에는 환불 완료로 바꾸지 않는다
--       미납 청구를 취소하면 같은 진단서에 새 청구를 만들 수 있으며 유효한 청구는 하나만 둔다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS certificate_fee (
    fee_id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '수수료 번호',
    intt_cd            VARCHAR(10)  NOT NULL COMMENT '기관 코드',
    doc_type           VARCHAR(30)  NOT NULL COMMENT '문서 종류',
    certificate_id     BIGINT       NOT NULL COMMENT '진단서 번호',
    certificate_number VARCHAR(40)  NOT NULL COMMENT '진단서 발급번호',
    patient_no         BIGINT       NOT NULL COMMENT '환자 번호',
    billed_amount      BIGINT       NOT NULL COMMENT '청구 금액',
    policy_version     VARCHAR(40)  NOT NULL COMMENT '청구 때 적용한 정책 버전',
    status             VARCHAR(20)  NOT NULL COMMENT '상태',
    payment_method     VARCHAR(20)  NULL COMMENT '결제 수단',
    approval_number    VARCHAR(40)  NULL COMMENT '승인 번호',
    active_key         VARCHAR(80)  NULL COMMENT '유효한 청구 키 취소되면 비움 같은 진단서에 유효한 청구는 하나만',
    paid_amount        BIGINT       NULL COMMENT '수납 금액 청구 금액과 같아야 함',
    payment_source     VARCHAR(20)  NULL COMMENT '수납 기록 출처 직원이 직접 입력하면 수동 입력',
    verification_status VARCHAR(30) NULL COMMENT '외부 결제 확인 상태 연동 전에는 외부 확인 안 됨',
    approval_key       VARCHAR(120) NULL COMMENT '같은 기관 같은 수단 같은 날 승인 번호 중복 방지 키',
    refund_required    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '환불 필요 표시 환불 완료가 아님',
    refund_required_at DATETIME(6)  NULL COMMENT '환불 필요로 표시한 시각',
    refund_required_reason VARCHAR(200) NULL COMMENT '환불 필요 사유',
    paid_by            BIGINT       NULL COMMENT '수납한 직원 번호',
    paid_at            DATETIME(6)  NULL COMMENT '수납 시각',
    closed_by          BIGINT       NULL COMMENT '취소 면제 환불을 처리한 직원 번호',
    closed_at          DATETIME(6)  NULL COMMENT '취소 면제 환불 시각',
    close_reason       VARCHAR(200) NULL COMMENT '취소 면제 환불 사유',
    version            BIGINT       NOT NULL COMMENT '변경 확인용 버전',
    created_by         BIGINT       NOT NULL COMMENT '청구한 직원 번호',
    created_at         DATETIME(6)  NOT NULL COMMENT '청구 시각',
    PRIMARY KEY (fee_id),
    UNIQUE KEY uk_certificate_fee_active (active_key),
    KEY idx_certificate_fee_certificate (intt_cd, doc_type, certificate_id),
    UNIQUE KEY uk_certificate_fee_approval (approval_key),
    KEY idx_certificate_fee_patient (intt_cd, patient_no),
    KEY idx_certificate_fee_refund (intt_cd, status, refund_required)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '제증명 수수료';
