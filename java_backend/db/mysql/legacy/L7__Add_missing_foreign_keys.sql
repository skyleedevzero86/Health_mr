-- =====================================================================================
-- 외래 키 걸기
-- 프로젝트: Health_mr
-- 설명: L5 로 만든 표와 예전 DB 에 빠진 연결에 외래 키를 건다
--       같은 표 같은 칸에 이미 외래 키가 있으면 이름이 달라도 넘어간다
--       연결이 끊긴 줄이 있으면 실패해서 멈춘다 그때는 끊긴 줄을 사람이 먼저 확인한다
-- =====================================================================================

-- 1. attendance user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'attendance' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `attendance` ADD CONSTRAINT `FK46cuxphi3uh5quom51s6i2q8x` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. blood_bank examination_id 에서 examination
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'examination_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `blood_bank` ADD CONSTRAINT `FKp40xbftlm22gaxe40edhbdad2` FOREIGN KEY (examination_id) REFERENCES `examination` (examination_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. blood_bank patient_no 에서 patient
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'patient_no' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `blood_bank` ADD CONSTRAINT `FK4wk1ywrp5xhak594f343yuqv2` FOREIGN KEY (patient_no) REFERENCES `patient` (patient_no)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. blood_bank treatment_id 에서 treatments
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'treatment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `blood_bank` ADD CONSTRAINT `FKbtpl30cjd6kfgosqr9uwnlilg` FOREIGN KEY (treatment_id) REFERENCES `treatments` (treatment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 5. blood_bank user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `blood_bank` ADD CONSTRAINT `FKv15gtw68qdhvfhujanncfrht` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 6. board user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board` ADD CONSTRAINT `FKfyf1fchnby6hndhlfaidier1r` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 7. board department_id 에서 department
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board' AND column_name = 'department_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board` ADD CONSTRAINT `FKhm6d68l5845fmsmn3cdlm431m` FOREIGN KEY (department_id) REFERENCES `department` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 8. board_comment user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_comment' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_comment` ADD CONSTRAINT `FK2w8mwltvfxebfwmreqg2q0x2a` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 9. board_comment board_id 에서 board
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_comment' AND column_name = 'board_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_comment` ADD CONSTRAINT `FKke01v1gkigv4065kfl3aavje6` FOREIGN KEY (board_id) REFERENCES `board` (board_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 10. board_comment parent_comment_id 에서 board_comment
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_comment' AND column_name = 'parent_comment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_comment` ADD CONSTRAINT `FKihvsyvxoqublisvjakix0ae8u` FOREIGN KEY (parent_comment_id) REFERENCES `board_comment` (comment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 11. board_file board_id 에서 board
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_file' AND column_name = 'board_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_file` ADD CONSTRAINT `FK7y5mp0lksehqt19ibjdx5xufo` FOREIGN KEY (board_id) REFERENCES `board` (board_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 12. board_hashtag board_id 에서 board
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_hashtag' AND column_name = 'board_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_hashtag` ADD CONSTRAINT `FKgnj9sg4e3ru7ta9sa7fss2nlv` FOREIGN KEY (board_id) REFERENCES `board` (board_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 13. board_like board_id 에서 board
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_like' AND column_name = 'board_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_like` ADD CONSTRAINT `FKk7rxm8vl1ptqqhwdj2sjmlpvq` FOREIGN KEY (board_id) REFERENCES `board` (board_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 14. board_like user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_like' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_like` ADD CONSTRAINT `FKpf406vodal6lejcg4fkwcjr2o` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 15. board_view board_id 에서 board
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_view' AND column_name = 'board_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_view` ADD CONSTRAINT `FK7talohqn5a3vsq3woq6gdmyrs` FOREIGN KEY (board_id) REFERENCES `board` (board_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 16. board_view user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'board_view' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `board_view` ADD CONSTRAINT `FK80j5va81vkru6i9g664c1eu4s` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 17. check_in department_id 에서 department
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'check_in' AND column_name = 'department_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `check_in` ADD CONSTRAINT `FKjopcbairhg2jf4cuiskhui1si` FOREIGN KEY (department_id) REFERENCES `department` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 18. disability patient_no 에서 patient
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'disability' AND column_name = 'patient_no' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `disability` ADD CONSTRAINT `FKh2xt6oplq0wx7oav0iptkc1pt` FOREIGN KEY (patient_no) REFERENCES `patient` (patient_no)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 19. doctor_treatment patient_no 에서 patient
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'doctor_treatment' AND column_name = 'patient_no' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `doctor_treatment` ADD CONSTRAINT `FKph3dekwqoigyrtn4ba3kqh8ss` FOREIGN KEY (patient_no) REFERENCES `patient` (patient_no)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 20. doctor_treatment user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'doctor_treatment' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `doctor_treatment` ADD CONSTRAINT `FKkfyha93h913nyn7mihkill33f` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 21. document_versions document_id 에서 medical_documents
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'document_versions' AND column_name = 'document_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `document_versions` ADD CONSTRAINT `FKpofrx2mja9mb78kehdwktvtsj` FOREIGN KEY (document_id) REFERENCES `medical_documents` (document_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 22. equipment_integration equipment_id 에서 equipment
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'equipment_integration' AND column_name = 'equipment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `equipment_integration` ADD CONSTRAINT `FKdohvq5wdgffo8x4wd7w2xr2jg` FOREIGN KEY (equipment_id) REFERENCES `equipment` (equipment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 23. equipment_journal equipment_id 에서 equipment
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'equipment_journal' AND column_name = 'equipment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `equipment_journal` ADD CONSTRAINT `FKo98mqq3y4cll8eb3jbv5t74dy` FOREIGN KEY (equipment_id) REFERENCES `equipment` (equipment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 24. equipment_journal user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'equipment_journal' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `equipment_journal` ADD CONSTRAINT `FKeh3krpbxwdmedo7v602mc9pq3` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 25. examination equipment_id 에서 equipment
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination' AND column_name = 'equipment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination` ADD CONSTRAINT `FKj5up1r0r464ox09hs9wh65ore` FOREIGN KEY (equipment_id) REFERENCES `equipment` (equipment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 26. examination_journal equipment_id 에서 equipment
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'equipment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_journal` ADD CONSTRAINT `FKp14749w9y3qtp55h57lwwj2ta` FOREIGN KEY (equipment_id) REFERENCES `equipment` (equipment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 27. examination_journal examination_id 에서 examination
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'examination_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_journal` ADD CONSTRAINT `FKtp9fqiqet7ot3dmiyyfoasjnk` FOREIGN KEY (examination_id) REFERENCES `examination` (examination_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 28. examination_journal patient_no 에서 patient
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'patient_no' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_journal` ADD CONSTRAINT `FK4708rtpwbcv5u0230q9lnye44` FOREIGN KEY (patient_no) REFERENCES `patient` (patient_no)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 29. examination_journal treatment_id 에서 treatments
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'treatment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_journal` ADD CONSTRAINT `FK6b4aiuddpjukppwimm2e39o75` FOREIGN KEY (treatment_id) REFERENCES `treatments` (treatment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 30. examination_journal user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_journal` ADD CONSTRAINT `FK43f5q71jy8tom92pasey2co96` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 31. examination_result examination_id 에서 examination
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'examination_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_result` ADD CONSTRAINT `FKn4s2xp5bmc1f0m49f4q7svj0m` FOREIGN KEY (examination_id) REFERENCES `examination` (examination_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 32. examination_result patient_no 에서 patient
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'patient_no' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_result` ADD CONSTRAINT `FKnhvge0hpotwcsnq655w2p7ip5` FOREIGN KEY (patient_no) REFERENCES `patient` (patient_no)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 33. examination_result treatment_id 에서 treatments
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'treatment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_result` ADD CONSTRAINT `FKok6kf6qawg6mdst94fibhd49t` FOREIGN KEY (treatment_id) REFERENCES `treatments` (treatment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 34. examination_schedule examination_id 에서 examination
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_schedule' AND column_name = 'examination_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_schedule` ADD CONSTRAINT `FK6d117h3rflunhp3qm30wmp52r` FOREIGN KEY (examination_id) REFERENCES `examination` (examination_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 35. examination_schedule patient_no 에서 patient
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_schedule' AND column_name = 'patient_no' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_schedule` ADD CONSTRAINT `FKn4n8w5h9l26e39f0efasnph09` FOREIGN KEY (patient_no) REFERENCES `patient` (patient_no)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 36. examination_schedule treatment_id 에서 treatments
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_schedule' AND column_name = 'treatment_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_schedule` ADD CONSTRAINT `FKe54yns00hrma7o4gsfl4kpw30` FOREIGN KEY (treatment_id) REFERENCES `treatments` (treatment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 37. examination_schedule user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'examination_schedule' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `examination_schedule` ADD CONSTRAINT `FK592groq2n7utle4dfxo5sdkdb` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 38. leave user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'leave' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `leave` ADD CONSTRAINT `FKlhsr5lku3hh2wk4s7lq0lgs1i` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 39. recess user_id 에서 user
SET @fk_exists = (SELECT COUNT(*) FROM information_schema.key_column_usage WHERE table_schema = DATABASE() AND table_name = 'recess' AND column_name = 'user_id' AND referenced_table_name IS NOT NULL);
SET @ddl = IF(@fk_exists = 0, 'ALTER TABLE `recess` ADD CONSTRAINT `FKnf1mns1o1rxvjra3bxax20g4e` FOREIGN KEY (user_id) REFERENCES `user` (id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
