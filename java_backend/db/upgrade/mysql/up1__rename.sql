-- =============================================================================
-- rename: 옛 이름 바꾸기
-- -----
-- 목적
-- - 예전 규칙으로 만든 표와 열의 이름을 지금 이름으로 바꾼다
-- 대상
-- - MySQL
-- 주의
-- - up1 rename 부터 up6 survey 까지 번호 순서로 실행한다
-- - 오류가 나면 바로 멈추고 원인을 고친 뒤 멈춘 파일부터 다시 실행한다
-- - 새 데이터베이스에는 실행하지 않는다 새 데이터베이스는 ms 묶음을 쓴다
-- - 실행하기 전에 데이터베이스를 백업하고 서버를 멈춘다
-- =============================================================================

-- ---
-- rename_legacy_tables_to_lowercase: 옛 표 이름을 소문자로 바꾸기
-- 예전 규칙으로 만든 DB 는 표 이름 첫 글자가 대문자다 지금 코드는 소문자 이름을 쓴다
-- 옛 이름만 있으면 바꾸고 새 이름만 있으면 넘어간다
-- 두 이름이 모두 있으면 어느 쪽이 맞는지 알 수 없으므로 멈춘다
-- 데이터는 옮기지 않고 이름만 바꾼다 여러 번 실행해도 결과가 같다
-- ---
-- 1. Contract 를 contract 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Contract');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'contract');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_contract',
           IF(@old_exists = 1, 'RENAME TABLE `Contract` TO `contract`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. Contract_relay 를 contract_relay 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Contract_relay');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'contract_relay');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_contract_relay',
           IF(@old_exists = 1, 'RENAME TABLE `Contract_relay` TO `contract_relay`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. Emergency_Treatments 를 emergency_treatments 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Emergency_Treatments');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'emergency_treatments');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_emergency_treatments',
           IF(@old_exists = 1, 'RENAME TABLE `Emergency_Treatments` TO `emergency_treatments`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. In_Treatments 를 in_treatments 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'In_Treatments');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'in_treatments');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_in_treatments',
           IF(@old_exists = 1, 'RENAME TABLE `In_Treatments` TO `in_treatments`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 5. Out_Treatments 를 out_treatments 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Out_Treatments');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'out_treatments');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_out_treatments',
           IF(@old_exists = 1, 'RENAME TABLE `Out_Treatments` TO `out_treatments`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 6. Patient 를 patient 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Patient');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'patient');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_patient',
           IF(@old_exists = 1, 'RENAME TABLE `Patient` TO `patient`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 7. Payment 를 payment 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Payment');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'payment');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_payment',
           IF(@old_exists = 1, 'RENAME TABLE `Payment` TO `payment`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 8. Prescription 를 prescription 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Prescription');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_prescription',
           IF(@old_exists = 1, 'RENAME TABLE `Prescription` TO `prescription`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 9. Prescription_Item 를 prescription_item 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Prescription_Item');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription_item');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_prescription_item',
           IF(@old_exists = 1, 'RENAME TABLE `Prescription_Item` TO `prescription_item`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 10. Reservation 를 reservation 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Reservation');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'reservation');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_reservation',
           IF(@old_exists = 1, 'RENAME TABLE `Reservation` TO `reservation`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 11. User 를 user 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'User');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'user');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_user',
           IF(@old_exists = 1, 'RENAME TABLE `User` TO `user`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- rename_legacy_camel_case_columns: 옛 열 이름을 소문자 밑줄 이름으로 바꾸기
-- 예전 규칙으로 만든 열은 createdDate 처럼 대문자가 섞여 있다 지금 코드는 created_date 처럼 쓴다
-- 표 이름 바꾸기를 먼저 실행해야 한다 0번 확인에서 옛 표가 남아 있으면 멈춘다
-- 옛 이름만 있으면 바꾸고 새 이름만 있으면 넘어간다 둘 다 있으면 멈춘다
-- 열의 종류와 값은 그대로 두고 이름만 바꾼다 연결된 외래 키와 색인은 MySQL 이 함께 고친다
-- ---
-- 0. 앞 단계 확인
-- 설명: 대문자로 시작하는 옛 표가 남아 있으면 표 이름 바꾸기를 먼저 실행하지 않은 것이므로 멈춘다
SET @legacy_left = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name IN ('Contract', 'Contract_relay', 'Emergency_Treatments', 'In_Treatments', 'Out_Treatments', 'Patient', 'Payment', 'Prescription', 'Prescription_Item', 'Reservation', 'User'));
SET @ddl = IF(@legacy_left > 0, 'SELECT 1 FROM rename_legacy_tables_first', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 1. audit_log 표 actionType 를 action_type 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'actionType');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'action_type');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `actionType` TO `action_type`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. audit_log 표 afterData 를 after_data 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'afterData');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'after_data');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `afterData` TO `after_data`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. audit_log 표 beforeData 를 before_data 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'beforeData');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'before_data');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `beforeData` TO `before_data`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. audit_log 표 createdAt 를 created_at 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'createdAt');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'created_at');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `createdAt` TO `created_at`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 5. audit_log 표 entityId 를 entity_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'entityId');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'entity_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `entityId` TO `entity_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 6. audit_log 표 entityType 를 entity_type 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'entityType');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'entity_type');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `entityType` TO `entity_type`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 7. audit_log 표 ipAddress 를 ip_address 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'ipAddress');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'ip_address');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `ipAddress` TO `ip_address`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 8. audit_log 표 userAgent 를 user_agent 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'userAgent');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'user_agent');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `userAgent` TO `user_agent`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 9. audit_log 표 userId 를 user_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'userId');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'audit_log' AND BINARY column_name = 'user_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_audit_log',
           IF(@old_exists = 1, 'ALTER TABLE `audit_log` RENAME COLUMN `userId` TO `user_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 10. check_in 표 checkIn_comment 를 check_in_comment 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'checkIn_comment');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'check_in_comment');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_check_in',
           IF(@old_exists = 1, 'ALTER TABLE `check_in` RENAME COLUMN `checkIn_comment` TO `check_in_comment`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 11. check_in 표 checkIn_date 를 check_in_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'checkIn_date');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'check_in_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_check_in',
           IF(@old_exists = 1, 'ALTER TABLE `check_in` RENAME COLUMN `checkIn_date` TO `check_in_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 12. check_in 표 checkIn_id 를 check_in_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'checkIn_id');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'check_in_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_check_in',
           IF(@old_exists = 1, 'ALTER TABLE `check_in` RENAME COLUMN `checkIn_id` TO `check_in_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 13. check_in 표 checkIn_status 를 check_in_status 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'checkIn_status');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'check_in_status');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_check_in',
           IF(@old_exists = 1, 'ALTER TABLE `check_in` RENAME COLUMN `checkIn_status` TO `check_in_status`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 14. check_in 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_check_in',
           IF(@old_exists = 1, 'ALTER TABLE `check_in` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 15. check_in 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'check_in' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_check_in',
           IF(@old_exists = 1, 'ALTER TABLE `check_in` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 16. contract 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'contract' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'contract' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_contract',
           IF(@old_exists = 1, 'ALTER TABLE `contract` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 17. contract 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'contract' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'contract' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_contract',
           IF(@old_exists = 1, 'ALTER TABLE `contract` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 18. contract_relay 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'contract_relay' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'contract_relay' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_contract_relay',
           IF(@old_exists = 1, 'ALTER TABLE `contract_relay` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 19. contract_relay 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'contract_relay' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'contract_relay' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_contract_relay',
           IF(@old_exists = 1, 'ALTER TABLE `contract_relay` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 20. department 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'department' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'department' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_department',
           IF(@old_exists = 1, 'ALTER TABLE `department` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 21. department 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'department' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'department' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_department',
           IF(@old_exists = 1, 'ALTER TABLE `department` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 22. diagnosis_certificate 표 certificateId 를 certificate_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'certificateId');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'certificate_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_diagnosis_certificate',
           IF(@old_exists = 1, 'ALTER TABLE `diagnosis_certificate` RENAME COLUMN `certificateId` TO `certificate_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 23. diagnosis_certificate 표 certificateNumber 를 certificate_number 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'certificateNumber');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'certificate_number');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_diagnosis_certificate',
           IF(@old_exists = 1, 'ALTER TABLE `diagnosis_certificate` RENAME COLUMN `certificateNumber` TO `certificate_number`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 24. diagnosis_certificate 표 clinicalFindings 를 clinical_findings 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'clinicalFindings');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'clinical_findings');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_diagnosis_certificate',
           IF(@old_exists = 1, 'ALTER TABLE `diagnosis_certificate` RENAME COLUMN `clinicalFindings` TO `clinical_findings`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 25. diagnosis_certificate 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_diagnosis_certificate',
           IF(@old_exists = 1, 'ALTER TABLE `diagnosis_certificate` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 26. diagnosis_certificate 표 diagnosisDate 를 diagnosis_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'diagnosisDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'diagnosis_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_diagnosis_certificate',
           IF(@old_exists = 1, 'ALTER TABLE `diagnosis_certificate` RENAME COLUMN `diagnosisDate` TO `diagnosis_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 27. diagnosis_certificate 표 diagnosisName 를 diagnosis_name 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'diagnosisName');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'diagnosis_name');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_diagnosis_certificate',
           IF(@old_exists = 1, 'ALTER TABLE `diagnosis_certificate` RENAME COLUMN `diagnosisName` TO `diagnosis_name`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 28. diagnosis_certificate 표 issuedAt 를 issued_at 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'issuedAt');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'issued_at');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_diagnosis_certificate',
           IF(@old_exists = 1, 'ALTER TABLE `diagnosis_certificate` RENAME COLUMN `issuedAt` TO `issued_at`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 29. diagnosis_certificate 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'diagnosis_certificate' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_diagnosis_certificate',
           IF(@old_exists = 1, 'ALTER TABLE `diagnosis_certificate` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 30. emergency_treatments 표 checkIn_id 를 check_in_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'emergency_treatments' AND BINARY column_name = 'checkIn_id');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'emergency_treatments' AND BINARY column_name = 'check_in_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_emergency_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `emergency_treatments` RENAME COLUMN `checkIn_id` TO `check_in_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 31. emergency_treatments 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'emergency_treatments' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'emergency_treatments' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_emergency_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `emergency_treatments` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 32. emergency_treatments 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'emergency_treatments' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'emergency_treatments' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_emergency_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `emergency_treatments` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 33. employment_history 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'employment_history' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'employment_history' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_employment_history',
           IF(@old_exists = 1, 'ALTER TABLE `employment_history` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 34. employment_history 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'employment_history' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'employment_history' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_employment_history',
           IF(@old_exists = 1, 'ALTER TABLE `employment_history` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 35. in_treatments 표 checkIn_id 를 check_in_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'in_treatments' AND BINARY column_name = 'checkIn_id');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'in_treatments' AND BINARY column_name = 'check_in_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_in_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `in_treatments` RENAME COLUMN `checkIn_id` TO `check_in_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 36. in_treatments 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'in_treatments' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'in_treatments' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_in_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `in_treatments` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 37. in_treatments 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'in_treatments' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'in_treatments' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_in_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `in_treatments` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 38. inpatient_statistics 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'inpatient_statistics' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'inpatient_statistics' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_inpatient_statistics',
           IF(@old_exists = 1, 'ALTER TABLE `inpatient_statistics` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 39. inpatient_statistics 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'inpatient_statistics' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'inpatient_statistics' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_inpatient_statistics',
           IF(@old_exists = 1, 'ALTER TABLE `inpatient_statistics` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 40. institution 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'institution' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'institution' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_institution',
           IF(@old_exists = 1, 'ALTER TABLE `institution` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 41. institution 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'institution' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'institution' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_institution',
           IF(@old_exists = 1, 'ALTER TABLE `institution` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 42. kcd_code 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'kcd_code' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'kcd_code' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_kcd_code',
           IF(@old_exists = 1, 'ALTER TABLE `kcd_code` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 43. kcd_code 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'kcd_code' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'kcd_code' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_kcd_code',
           IF(@old_exists = 1, 'ALTER TABLE `kcd_code` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 44. kcd_code 표 nameEnglish 를 name_english 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'kcd_code' AND BINARY column_name = 'nameEnglish');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'kcd_code' AND BINARY column_name = 'name_english');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_kcd_code',
           IF(@old_exists = 1, 'ALTER TABLE `kcd_code` RENAME COLUMN `nameEnglish` TO `name_english`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 45. kcd_code 표 nameKorean 를 name_korean 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'kcd_code' AND BINARY column_name = 'nameKorean');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'kcd_code' AND BINARY column_name = 'name_korean');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_kcd_code',
           IF(@old_exists = 1, 'ALTER TABLE `kcd_code` RENAME COLUMN `nameKorean` TO `name_korean`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 46. medical_fee 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_fee' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_fee' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_medical_fee',
           IF(@old_exists = 1, 'ALTER TABLE `medical_fee` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 47. medical_fee 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_fee' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_fee' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_medical_fee',
           IF(@old_exists = 1, 'ALTER TABLE `medical_fee` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 48. medical_procedure_code_statistics 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_procedure_code_statistics' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_procedure_code_statistics' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_medical_procedure_code_statistics',
           IF(@old_exists = 1, 'ALTER TABLE `medical_procedure_code_statistics` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 49. medical_procedure_code_statistics 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_procedure_code_statistics' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_procedure_code_statistics' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_medical_procedure_code_statistics',
           IF(@old_exists = 1, 'ALTER TABLE `medical_procedure_code_statistics` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 50. medical_type 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_type' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_type' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_medical_type',
           IF(@old_exists = 1, 'ALTER TABLE `medical_type` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 51. medical_type 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_type' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'medical_type' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_medical_type',
           IF(@old_exists = 1, 'ALTER TABLE `medical_type` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 52. message 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'message' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'message' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_message',
           IF(@old_exists = 1, 'ALTER TABLE `message` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 53. message 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'message' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'message' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_message',
           IF(@old_exists = 1, 'ALTER TABLE `message` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 54. message_read 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'message_read' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'message_read' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_message_read',
           IF(@old_exists = 1, 'ALTER TABLE `message_read` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 55. message_read 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'message_read' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'message_read' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_message_read',
           IF(@old_exists = 1, 'ALTER TABLE `message_read` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 56. out_treatments 표 checkIn_id 를 check_in_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'out_treatments' AND BINARY column_name = 'checkIn_id');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'out_treatments' AND BINARY column_name = 'check_in_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_out_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `out_treatments` RENAME COLUMN `checkIn_id` TO `check_in_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 57. out_treatments 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'out_treatments' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'out_treatments' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_out_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `out_treatments` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 58. out_treatments 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'out_treatments' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'out_treatments' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_out_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `out_treatments` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 59. patient 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'patient' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'patient' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_patient',
           IF(@old_exists = 1, 'ALTER TABLE `patient` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 60. patient 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'patient' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'patient' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_patient',
           IF(@old_exists = 1, 'ALTER TABLE `patient` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 61. patient 표 patient_hypass_YN 를 patient_hypass_yn 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'patient' AND BINARY column_name = 'patient_hypass_YN');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'patient' AND BINARY column_name = 'patient_hypass_yn');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_patient',
           IF(@old_exists = 1, 'ALTER TABLE `patient` RENAME COLUMN `patient_hypass_YN` TO `patient_hypass_yn`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 62. payment 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'payment' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'payment' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_payment',
           IF(@old_exists = 1, 'ALTER TABLE `payment` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 63. payment 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'payment' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'payment' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_payment',
           IF(@old_exists = 1, 'ALTER TABLE `payment` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 64. prescription 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_prescription',
           IF(@old_exists = 1, 'ALTER TABLE `prescription` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 65. prescription 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_prescription',
           IF(@old_exists = 1, 'ALTER TABLE `prescription` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 66. prescription_item 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription_item' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription_item' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_prescription_item',
           IF(@old_exists = 1, 'ALTER TABLE `prescription_item` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 67. prescription_item 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription_item' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription_item' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_prescription_item',
           IF(@old_exists = 1, 'ALTER TABLE `prescription_item` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 68. reservation 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'reservation' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'reservation' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_reservation',
           IF(@old_exists = 1, 'ALTER TABLE `reservation` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 69. reservation 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'reservation' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'reservation' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_reservation',
           IF(@old_exists = 1, 'ALTER TABLE `reservation` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 70. reservation 표 reservation_YN 를 reservation_yn 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'reservation' AND BINARY column_name = 'reservation_YN');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'reservation' AND BINARY column_name = 'reservation_yn');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_reservation',
           IF(@old_exists = 1, 'ALTER TABLE `reservation` RENAME COLUMN `reservation_YN` TO `reservation_yn`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 71. treatment_department_statistics 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatment_department_statistics' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatment_department_statistics' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_treatment_department_statistics',
           IF(@old_exists = 1, 'ALTER TABLE `treatment_department_statistics` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 72. treatment_department_statistics 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatment_department_statistics' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatment_department_statistics' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_treatment_department_statistics',
           IF(@old_exists = 1, 'ALTER TABLE `treatment_department_statistics` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 73. treatments 표 checkIn_id 를 check_in_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatments' AND BINARY column_name = 'checkIn_id');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatments' AND BINARY column_name = 'check_in_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `treatments` RENAME COLUMN `checkIn_id` TO `check_in_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 74. treatments 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatments' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatments' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `treatments` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 75. treatments 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatments' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'treatments' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_treatments',
           IF(@old_exists = 1, 'ALTER TABLE `treatments` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 76. user 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user',
           IF(@old_exists = 1, 'ALTER TABLE `user` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 77. user 표 hireDate 를 hire_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user' AND BINARY column_name = 'hireDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user' AND BINARY column_name = 'hire_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user',
           IF(@old_exists = 1, 'ALTER TABLE `user` RENAME COLUMN `hireDate` TO `hire_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 78. user 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user',
           IF(@old_exists = 1, 'ALTER TABLE `user` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 79. user_activity_log 표 activityTime 를 activity_time 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'activityTime');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'activity_time');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user_activity_log',
           IF(@old_exists = 1, 'ALTER TABLE `user_activity_log` RENAME COLUMN `activityTime` TO `activity_time`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 80. user_activity_log 표 activityType 를 activity_type 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'activityType');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'activity_type');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user_activity_log',
           IF(@old_exists = 1, 'ALTER TABLE `user_activity_log` RENAME COLUMN `activityType` TO `activity_type`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 81. user_activity_log 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user_activity_log',
           IF(@old_exists = 1, 'ALTER TABLE `user_activity_log` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 82. user_activity_log 표 ipAddress 를 ip_address 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'ipAddress');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'ip_address');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user_activity_log',
           IF(@old_exists = 1, 'ALTER TABLE `user_activity_log` RENAME COLUMN `ipAddress` TO `ip_address`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 83. user_activity_log 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user_activity_log',
           IF(@old_exists = 1, 'ALTER TABLE `user_activity_log` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 84. user_activity_log 표 userAgent 를 user_agent 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'userAgent');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_activity_log' AND BINARY column_name = 'user_agent');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user_activity_log',
           IF(@old_exists = 1, 'ALTER TABLE `user_activity_log` RENAME COLUMN `userAgent` TO `user_agent`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 85. user_institution 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_institution' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_institution' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user_institution',
           IF(@old_exists = 1, 'ALTER TABLE `user_institution` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 86. user_institution 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_institution' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'user_institution' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_user_institution',
           IF(@old_exists = 1, 'ALTER TABLE `user_institution` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
