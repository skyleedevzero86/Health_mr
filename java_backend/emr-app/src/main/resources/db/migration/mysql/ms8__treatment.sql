-- =============================================================================
-- treatment: 진료의 취소 사유 칸과 고친 번호 칸
-- -----
-- 목적
-- - 진료를 취소해도 적어 둔 소견이 지워지지 않게 사유를 따로 적는다
-- - 먼저 연 화면의 소견이 그사이 저장된 소견을 덮지 못하게 한다
-- 대상
-- - MySQL
-- 주의
-- - 새 데이터베이스에서 ms7 다음에 한 번만 실행한다
-- - 이미 쓰는 데이터베이스에는 이 파일 대신 up8 을 실행한다
-- - 되돌릴 때는 db rollback mysql 폴더의 down8 을 실행한다
-- =============================================================================

-- ---
-- treatments_cancel_reason: 진료 취소 사유
-- ---
ALTER TABLE treatments ADD COLUMN cancel_reason VARCHAR(200) NULL COMMENT '진료 취소 사유';

-- ---
-- treatments_revision_no: 진료를 고친 번호
-- ---
ALTER TABLE treatments ADD COLUMN revision_no INT NOT NULL DEFAULT 0 COMMENT '진료를 고칠 때마다 하나씩 느는 번호';
