-- =====================================================================================
-- 옛 표 이름을 소문자로 바꾸기
-- 프로젝트: Health_mr
-- 설명: 예전 규칙으로 만든 DB 는 표 이름 첫 글자가 대문자다 지금 코드는 소문자 이름을 쓴다
--       옛 이름만 있으면 바꾸고 새 이름만 있으면 넘어간다
--       두 이름이 모두 있으면 어느 쪽이 맞는지 알 수 없으므로 멈춘다
--       데이터는 옮기지 않고 이름만 바꾼다 여러 번 실행해도 결과가 같다
-- =====================================================================================

-- =====================================================================================
-- 1. Contract 를 contract 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Contract');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'contract');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_contract',
           IF(@old_exists = 1, 'RENAME TABLE `Contract` TO `contract`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 2. Contract_relay 를 contract_relay 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Contract_relay');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'contract_relay');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_contract_relay',
           IF(@old_exists = 1, 'RENAME TABLE `Contract_relay` TO `contract_relay`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 3. Emergency_Treatments 를 emergency_treatments 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Emergency_Treatments');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'emergency_treatments');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_emergency_treatments',
           IF(@old_exists = 1, 'RENAME TABLE `Emergency_Treatments` TO `emergency_treatments`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 4. In_Treatments 를 in_treatments 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'In_Treatments');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'in_treatments');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_in_treatments',
           IF(@old_exists = 1, 'RENAME TABLE `In_Treatments` TO `in_treatments`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 5. Out_Treatments 를 out_treatments 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Out_Treatments');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'out_treatments');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_out_treatments',
           IF(@old_exists = 1, 'RENAME TABLE `Out_Treatments` TO `out_treatments`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 6. Patient 를 patient 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Patient');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'patient');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_patient',
           IF(@old_exists = 1, 'RENAME TABLE `Patient` TO `patient`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 7. Payment 를 payment 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Payment');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'payment');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_payment',
           IF(@old_exists = 1, 'RENAME TABLE `Payment` TO `payment`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 8. Prescription 를 prescription 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Prescription');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_prescription',
           IF(@old_exists = 1, 'RENAME TABLE `Prescription` TO `prescription`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 9. Prescription_Item 를 prescription_item 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Prescription_Item');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'prescription_item');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_prescription_item',
           IF(@old_exists = 1, 'RENAME TABLE `Prescription_Item` TO `prescription_item`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 10. Reservation 를 reservation 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'Reservation');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'reservation');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_reservation',
           IF(@old_exists = 1, 'RENAME TABLE `Reservation` TO `reservation`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 11. User 를 user 로
-- 설명: 옛 이름과 새 이름이 있는지 센다
-- =====================================================================================
SET @old_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'User');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name = 'user');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_table_both_names_exist_user',
           IF(@old_exists = 1, 'RENAME TABLE `User` TO `user`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
