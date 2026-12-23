-- =====================================================================================
-- 남은 옛 열 이름을 소문자 밑줄 이름으로 바꾸기
-- 프로젝트: Health_mr
-- 설명: L2 가 바꾸지 않은 22개 표의 열 47개를 지금 코드가 쓰는 이름으로 바꾼다
--       L2 는 이미 적용한 곳이 있어 고치지 않고 새 파일로 나눴다
--       L1 부터 L7 을 먼저 실행해야 한다
--       옛 이름만 있으면 바꾸고 새 이름만 있으면 넘어간다 둘 다 있으면 멈춘다
--       열의 종류와 값은 그대로 두고 이름만 바꾼다 연결된 외래 키와 색인은 MySQL 이 함께 고친다
-- =====================================================================================

-- 0. 앞 단계 확인
-- 설명: 대문자로 시작하는 옛 표가 남아 있으면 L1 을 먼저 실행하지 않은 것이므로 멈춘다
SET @legacy_left = (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND BINARY table_name IN ('Contract', 'Contract_relay', 'Emergency_Treatments', 'In_Treatments', 'Out_Treatments', 'Patient', 'Payment', 'Prescription', 'Prescription_Item', 'Reservation', 'User'));
SET @ddl = IF(@legacy_left > 0, 'SELECT 1 FROM run_l1_before_this_file', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 1. attendance 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'attendance' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'attendance' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_attendance',
           IF(@old_exists = 1, 'ALTER TABLE `attendance` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. attendance 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'attendance' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'attendance' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_attendance',
           IF(@old_exists = 1, 'ALTER TABLE `attendance` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. blood_bank 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'blood_bank' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'blood_bank' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_blood_bank',
           IF(@old_exists = 1, 'ALTER TABLE `blood_bank` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. blood_bank 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'blood_bank' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'blood_bank' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_blood_bank',
           IF(@old_exists = 1, 'ALTER TABLE `blood_bank` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 5. board 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board',
           IF(@old_exists = 1, 'ALTER TABLE `board` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 6. board 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board',
           IF(@old_exists = 1, 'ALTER TABLE `board` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 7. board_comment 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_comment' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_comment' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_comment',
           IF(@old_exists = 1, 'ALTER TABLE `board_comment` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 8. board_comment 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_comment' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_comment' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_comment',
           IF(@old_exists = 1, 'ALTER TABLE `board_comment` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 9. board_file 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_file' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_file' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_file',
           IF(@old_exists = 1, 'ALTER TABLE `board_file` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 10. board_file 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_file' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_file' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_file',
           IF(@old_exists = 1, 'ALTER TABLE `board_file` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 11. board_hashtag 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_hashtag' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_hashtag' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_hashtag',
           IF(@old_exists = 1, 'ALTER TABLE `board_hashtag` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 12. board_hashtag 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_hashtag' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_hashtag' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_hashtag',
           IF(@old_exists = 1, 'ALTER TABLE `board_hashtag` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 13. board_like 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_like' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_like' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_like',
           IF(@old_exists = 1, 'ALTER TABLE `board_like` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 14. board_like 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_like' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_like' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_like',
           IF(@old_exists = 1, 'ALTER TABLE `board_like` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 15. board_view 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_view' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_view' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_view',
           IF(@old_exists = 1, 'ALTER TABLE `board_view` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 16. board_view 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_view' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'board_view' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_board_view',
           IF(@old_exists = 1, 'ALTER TABLE `board_view` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 17. disability 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'disability' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'disability' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_disability',
           IF(@old_exists = 1, 'ALTER TABLE `disability` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 18. disability 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'disability' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'disability' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_disability',
           IF(@old_exists = 1, 'ALTER TABLE `disability` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 19. disability_care_institution 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'disability_care_institution' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'disability_care_institution' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_disability_care_institution',
           IF(@old_exists = 1, 'ALTER TABLE `disability_care_institution` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 20. disability_care_institution 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'disability_care_institution' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'disability_care_institution' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_disability_care_institution',
           IF(@old_exists = 1, 'ALTER TABLE `disability_care_institution` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 21. doctor_treatment 표 doctorTreatment_id 를 doctor_treatment_id 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'doctorTreatment_id');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'doctor_treatment_id');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_doctor_treatment',
           IF(@old_exists = 1, 'ALTER TABLE `doctor_treatment` RENAME COLUMN `doctorTreatment_id` TO `doctor_treatment_id`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 22. doctor_treatment 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_doctor_treatment',
           IF(@old_exists = 1, 'ALTER TABLE `doctor_treatment` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 23. doctor_treatment 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_doctor_treatment',
           IF(@old_exists = 1, 'ALTER TABLE `doctor_treatment` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 24. doctor_treatment 표 doctorTreatment_endtime 를 doctor_treatment_endtime 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'doctorTreatment_endtime');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'doctor_treatment_endtime');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_doctor_treatment',
           IF(@old_exists = 1, 'ALTER TABLE `doctor_treatment` RENAME COLUMN `doctorTreatment_endtime` TO `doctor_treatment_endtime`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 25. doctor_treatment 표 doctorTreatment_starttime 를 doctor_treatment_starttime 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'doctorTreatment_starttime');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'doctor_treatment' AND BINARY column_name = 'doctor_treatment_starttime');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_doctor_treatment',
           IF(@old_exists = 1, 'ALTER TABLE `doctor_treatment` RENAME COLUMN `doctorTreatment_starttime` TO `doctor_treatment_starttime`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 26. equipment 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_equipment',
           IF(@old_exists = 1, 'ALTER TABLE `equipment` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 27. equipment 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_equipment',
           IF(@old_exists = 1, 'ALTER TABLE `equipment` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 28. equipment_integration 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment_integration' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment_integration' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_equipment_integration',
           IF(@old_exists = 1, 'ALTER TABLE `equipment_integration` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 29. equipment_integration 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment_integration' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment_integration' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_equipment_integration',
           IF(@old_exists = 1, 'ALTER TABLE `equipment_integration` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 30. equipment_journal 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment_journal' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment_journal' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_equipment_journal',
           IF(@old_exists = 1, 'ALTER TABLE `equipment_journal` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 31. equipment_journal 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment_journal' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'equipment_journal' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_equipment_journal',
           IF(@old_exists = 1, 'ALTER TABLE `equipment_journal` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 32. examination 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_examination',
           IF(@old_exists = 1, 'ALTER TABLE `examination` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 33. examination 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_examination',
           IF(@old_exists = 1, 'ALTER TABLE `examination` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 34. examination_journal 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_journal' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_journal' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_examination_journal',
           IF(@old_exists = 1, 'ALTER TABLE `examination_journal` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 35. examination_journal 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_journal' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_journal' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_examination_journal',
           IF(@old_exists = 1, 'ALTER TABLE `examination_journal` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 36. examination_result 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_result' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_result' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_examination_result',
           IF(@old_exists = 1, 'ALTER TABLE `examination_result` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 37. examination_result 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_result' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_result' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_examination_result',
           IF(@old_exists = 1, 'ALTER TABLE `examination_result` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 38. examination_schedule 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_schedule' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_schedule' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_examination_schedule',
           IF(@old_exists = 1, 'ALTER TABLE `examination_schedule` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 39. examination_schedule 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_schedule' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'examination_schedule' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_examination_schedule',
           IF(@old_exists = 1, 'ALTER TABLE `examination_schedule` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 40. health_checkup_institution 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'health_checkup_institution' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'health_checkup_institution' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_health_checkup_institution',
           IF(@old_exists = 1, 'ALTER TABLE `health_checkup_institution` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 41. health_checkup_institution 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'health_checkup_institution' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'health_checkup_institution' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_health_checkup_institution',
           IF(@old_exists = 1, 'ALTER TABLE `health_checkup_institution` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 42. holiday 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'holiday' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'holiday' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_holiday',
           IF(@old_exists = 1, 'ALTER TABLE `holiday` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 43. holiday 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'holiday' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'holiday' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_holiday',
           IF(@old_exists = 1, 'ALTER TABLE `holiday` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 44. leave 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'leave' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'leave' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_leave',
           IF(@old_exists = 1, 'ALTER TABLE `leave` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 45. leave 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'leave' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'leave' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_leave',
           IF(@old_exists = 1, 'ALTER TABLE `leave` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 46. recess 표 createdDate 를 created_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'recess' AND BINARY column_name = 'createdDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'recess' AND BINARY column_name = 'created_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_recess',
           IF(@old_exists = 1, 'ALTER TABLE `recess` RENAME COLUMN `createdDate` TO `created_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 47. recess 표 lastModifiedDate 를 last_modified_date 로
SET @old_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'recess' AND BINARY column_name = 'lastModifiedDate');
SET @new_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND BINARY table_name = 'recess' AND BINARY column_name = 'last_modified_date');
SET @ddl = IF(@old_exists = 1 AND @new_exists = 1, 'SELECT 1 FROM legacy_column_both_names_exist_recess',
           IF(@old_exists = 1, 'ALTER TABLE `recess` RENAME COLUMN `lastModifiedDate` TO `last_modified_date`', 'SELECT 1'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
