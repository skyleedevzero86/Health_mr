-- =============================================================================
-- missing: 빠진 표와 제약 채우기
-- -----
-- 목적
-- - 예전 데이터베이스에 없던 표와 중복 금지와 외래 키를 더한다
-- 대상
-- - MySQL
-- 주의
-- - up1 rename 부터 up6 survey 까지 번호 순서로 실행한다
-- - 오류가 나면 바로 멈추고 원인을 고친 뒤 멈춘 파일부터 다시 실행한다
-- - 새 데이터베이스에는 실행하지 않는다 새 데이터베이스는 ms 묶음을 쓴다
-- - 실행하기 전에 데이터베이스를 백업하고 서버를 멈춘다
-- =============================================================================

-- ---
-- create_tables_without_migration: 마이그레이션 파일이 없는 표 만들기
-- 새 DB 에서는 앱이 처음 뜰 때 이 표들이 만들어졌다 예전 DB 에는 없다
-- 표 정의는 현재 코드에서 뽑은 MySQL 정의를 그대로 옮겼다
-- 이미 있으면 넘어간다 외래 키와 중복 금지는 뒤의 절에서 따로 건다
-- leave 는 MySQL 이 따로 쓰는 낱말이라 이름을 따옴표로 감싼다
-- 앞의 up2 파일이 만드는 표는 여기서 만들지 않는다
-- ---
-- 1. attendance
CREATE TABLE IF NOT EXISTS attendance ( attendance_id bigint not null auto_increment, attendance_time datetime(6) not null, created_date datetime(6), end_time datetime(6), last_modified_date datetime(6), user_id bigint not null, intt_cd varchar(10), location varchar(200), remarks varchar(500), attendance_type enum ('AWAY','CHECK_IN','CHECK_OUT','EDUCATION','FIELD_WORK','MEAL') not null, primary key (attendance_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 2. blood_bank
CREATE TABLE IF NOT EXISTS blood_bank ( blood_bank_id bigint not null auto_increment, created_date datetime(6), examination_id bigint not null, examination_time datetime(6), last_modified_date datetime(6), patient_no bigint not null, treatment_id bigint not null, user_id bigint not null, blood_type varchar(10), intt_cd varchar(10), primary key (blood_bank_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 3. board
CREATE TABLE IF NOT EXISTS board ( deleted bit not null, board_id bigint not null auto_increment, comment_count bigint not null, created_at datetime(6) not null, created_date datetime(6), department_id bigint, last_modified_date datetime(6), like_count bigint not null, updated_at datetime(6), user_id bigint not null, view_count bigint not null, intt_cd varchar(10), title varchar(200) not null, content TEXT not null, board_type enum ('DEPARTMENT','GENERAL','NOTICE') not null, notice_type enum ('ALERT','GENERAL'), primary key (board_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 4. board_comment
CREATE TABLE IF NOT EXISTS board_comment ( deleted bit not null, board_id bigint not null, comment_id bigint not null auto_increment, created_at datetime(6) not null, created_date datetime(6), last_modified_date datetime(6), parent_comment_id bigint, updated_at datetime(6), user_id bigint not null, intt_cd varchar(10), content varchar(1000) not null, primary key (comment_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 5. board_file
CREATE TABLE IF NOT EXISTS board_file ( deleted bit not null, board_id bigint not null, created_date datetime(6), file_id bigint not null auto_increment, file_size bigint not null, last_modified_date datetime(6), intt_cd varchar(10), content_type varchar(100), file_path varchar(500) not null, original_filename varchar(255) not null, saved_filename varchar(255) not null, primary key (file_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 6. board_hashtag
CREATE TABLE IF NOT EXISTS board_hashtag ( board_id bigint not null, created_date datetime(6), hashtag_id bigint not null auto_increment, last_modified_date datetime(6), intt_cd varchar(10), tag varchar(50) not null, primary key (hashtag_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 7. board_like
CREATE TABLE IF NOT EXISTS board_like ( board_id bigint not null, created_at datetime(6) not null, created_date datetime(6), last_modified_date datetime(6), like_id bigint not null auto_increment, user_id bigint not null, intt_cd varchar(10), primary key (like_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 8. board_view
CREATE TABLE IF NOT EXISTS board_view ( board_id bigint not null, created_date datetime(6), last_modified_date datetime(6), user_id bigint not null, view_id bigint not null auto_increment, viewed_at datetime(6) not null, intt_cd varchar(10), primary key (view_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 9. disability
CREATE TABLE IF NOT EXISTS disability ( assistive_device_yn bit not null, created_date datetime(6), disability_id bigint not null auto_increment, last_modified_date datetime(6), patient_no bigint not null, disability_grade varchar(10) not null, intt_cd varchar(10), disability_type varchar(50), disability_device_type varchar(100), primary key (disability_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 10. disability_care_institution
CREATE TABLE IF NOT EXISTS disability_care_institution ( is_active bit not null, latitude float(53), longitude float(53), created_date datetime(6), institution_id bigint not null auto_increment, last_modified_date datetime(6), intt_cd varchar(10), institution_type varchar(20) not null, service_type varchar(50) not null, sido varchar(50), sigungu varchar(50), institution_name varchar(200) not null, address varchar(500) not null, primary key (institution_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 11. doctor_treatment
CREATE TABLE IF NOT EXISTS doctor_treatment ( created_date datetime(6), doctor_treatment_endtime datetime(6), doctor_treatment_id bigint not null auto_increment, doctor_treatment_starttime datetime(6) not null, last_modified_date datetime(6), patient_no bigint not null, user_id bigint not null, intt_cd varchar(10), primary key (doctor_treatment_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 12. equipment
CREATE TABLE IF NOT EXISTS equipment ( equipment_schedule date, created_date datetime(6), equipment_id bigint not null auto_increment, last_modified_date datetime(6), intt_cd varchar(10), equipment_state varchar(20) not null, equipment_location varchar(100) not null, equipment_manufacturer varchar(100) not null, equipment_name varchar(100) not null, equipment_product_number varchar(100) not null, primary key (equipment_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 13. equipment_integration
CREATE TABLE IF NOT EXISTS equipment_integration ( created_date datetime(6), equipment_id bigint not null, integration_id bigint not null auto_increment, last_modified_date datetime(6), last_sync_time datetime(6), intt_cd varchar(10), api_key varchar(500), api_secret varchar(500), fhir_endpoint_url varchar(500), his_endpoint_url varchar(500), hl7_endpoint_url varchar(500), integration_config TEXT, integration_protocol enum ('CUSTOM','DICOM','FHIR','HL7','REST','SOAP') not null, integration_status enum ('ACTIVE','ERROR','INACTIVE','TESTING') not null, integration_type enum ('EMR','HIS','LIS','PACS','RIS') not null, primary key (integration_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 14. equipment_journal
CREATE TABLE IF NOT EXISTS equipment_journal ( equipment_inspection_date date, created_date datetime(6), equipment_id bigint not null, equipment_journal_id bigint not null auto_increment, last_modified_date datetime(6), user_id bigint not null, intt_cd varchar(10), equipment_inspection_notes TEXT, equipment_inspection_records TEXT, equipment_inspection_result TEXT, primary key (equipment_journal_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 15. examination
CREATE TABLE IF NOT EXISTS examination ( created_date datetime(6), equipment_id bigint, examination_id bigint not null auto_increment, examination_price bigint not null check ((examination_price>=0)), last_modified_date datetime(6), intt_cd varchar(10), examination_type varchar(50) not null, examination_location varchar(100) not null, examination_name varchar(100) not null, examination_constraints TEXT, primary key (examination_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 16. examination_journal
CREATE TABLE IF NOT EXISTS examination_journal ( examination_equipment_usage bit, created_date datetime(6), equipment_id bigint not null, examination_id bigint not null, examination_journal_id bigint not null auto_increment, examination_time datetime(6), last_modified_date datetime(6), patient_no bigint not null, treatment_id bigint not null, user_id bigint not null, intt_cd varchar(10), examination_notes TEXT, primary key (examination_journal_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 17. examination_result
CREATE TABLE IF NOT EXISTS examination_result ( examination_date date, examination_normal bit, created_date datetime(6), examination_id bigint not null, examination_result_id bigint not null auto_increment, last_modified_date datetime(6), patient_no bigint not null, treatment_id bigint not null, intt_cd varchar(10), examination_notes TEXT, examination_result TEXT, primary key (examination_result_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 18. examination_schedule
CREATE TABLE IF NOT EXISTS examination_schedule ( examination_date date, created_date datetime(6), examination_id bigint not null, examination_schedule_id bigint not null auto_increment, last_modified_date datetime(6), patient_no bigint not null, treatment_id bigint not null, user_id bigint not null, intt_cd varchar(10), primary key (examination_schedule_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 19. health_checkup_institution
CREATE TABLE IF NOT EXISTS health_checkup_institution ( data_date date, is_active bit not null, latitude float(53), longitude float(53), created_date datetime(6), institution_id bigint not null auto_increment, last_modified_date datetime(6), intt_cd varchar(10), region_code varchar(10), phone_number varchar(20), institution_type varchar(50) not null, region_name varchar(50), sido varchar(50), sigungu varchar(50), data_source varchar(100), institution_name varchar(200) not null, address varchar(500) not null, primary key (institution_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 20. holiday
CREATE TABLE IF NOT EXISTS holiday ( holiday_date date not null, holiday_national bit not null, created_date datetime(6), id bigint not null auto_increment, last_modified_date datetime(6), intt_cd varchar(10), holiday_reason varchar(255), primary key (id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 21. leave
CREATE TABLE IF NOT EXISTS `leave` ( end_date date not null, start_date date not null, created_date datetime(6), last_modified_date datetime(6), leave_id bigint not null auto_increment, user_id bigint not null, intt_cd varchar(10), status varchar(20) not null, reason varchar(500), leave_type enum ('ANNUAL','ETC','SICK') not null, primary key (leave_id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 22. recess
CREATE TABLE IF NOT EXISTS recess ( created_date datetime(6), id bigint not null auto_increment, last_modified_date datetime(6), recess_end datetime(6) not null, recess_start datetime(6) not null, user_id bigint not null, intt_cd varchar(10), recess_reason varchar(255), primary key (id) ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- ---
-- add_missing_unique_constraints: 중복 금지 걸기
-- 현재 코드가 기대하는 중복 금지 가운데 예전 DB 와 앞 절에서 만든 표에 없는 것을 건다
-- 같은 이름이 이미 있으면 넘어간다
-- 이미 중복된 줄이 있으면 중복 금지 추가가 실패해서 이 파일도 멈춘다 그때는 중복 줄을 사람이 먼저 확인한다
-- 기존 줄은 지우거나 고치지 않는다
-- ---
-- 1. board_like UK4mlrb4fl1gy2ceeapelkgeqmr
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'board_like' AND index_name = 'UK4mlrb4fl1gy2ceeapelkgeqmr');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `board_like` ADD CONSTRAINT `UK4mlrb4fl1gy2ceeapelkgeqmr` UNIQUE (board_id, user_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. board_view UK50oibx5esnlobqdepg81bmgmh
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'board_view' AND index_name = 'UK50oibx5esnlobqdepg81bmgmh');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `board_view` ADD CONSTRAINT `UK50oibx5esnlobqdepg81bmgmh` UNIQUE (board_id, user_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. check_in uk_checkin_patient_day_dept
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'check_in' AND index_name = 'uk_checkin_patient_day_dept');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `check_in` ADD CONSTRAINT `uk_checkin_patient_day_dept` UNIQUE (patient_no, checkin_day, department_id, dup_slot)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. disability UKev4jfwp00uck7rf03n9lhlois
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'disability' AND index_name = 'UKev4jfwp00uck7rf03n9lhlois');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `disability` ADD CONSTRAINT `UKev4jfwp00uck7rf03n9lhlois` UNIQUE (patient_no)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 5. equipment_integration UKt4kyo5c2xssyde9v25e0qgur1
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'equipment_integration' AND index_name = 'UKt4kyo5c2xssyde9v25e0qgur1');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `equipment_integration` ADD CONSTRAINT `UKt4kyo5c2xssyde9v25e0qgur1` UNIQUE (equipment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 6. holiday UKiisa3bs26eq2s7u0w4banjopt
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'holiday' AND index_name = 'UKiisa3bs26eq2s7u0w4banjopt');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `holiday` ADD CONSTRAINT `UKiisa3bs26eq2s7u0w4banjopt` UNIQUE (holiday_date)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 7. payment UKpnmu5jywov1b5r3qo2nnsj6jb
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'payment' AND index_name = 'UKpnmu5jywov1b5r3qo2nnsj6jb');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `payment` ADD CONSTRAINT `UKpnmu5jywov1b5r3qo2nnsj6jb` UNIQUE (treatment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 8. treatments UKeermxfdrqp5ncf2qmpmvxmheo
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'treatments' AND index_name = 'UKeermxfdrqp5ncf2qmpmvxmheo');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `treatments` ADD CONSTRAINT `UKeermxfdrqp5ncf2qmpmvxmheo` UNIQUE (check_in_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---
-- add_missing_foreign_keys: 외래 키 걸기
-- 앞에서 만든 표와 예전 DB 에 빠진 연결에 외래 키를 건다
-- 같은 표 같은 칸에 이미 외래 키가 있으면 이름이 달라도 넘어간다
-- 연결이 끊긴 줄이 있으면 실패해서 멈춘다 그때는 끊긴 줄을 사람이 먼저 확인한다
-- ---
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

-- ---
-- rename_remaining_camel_case_columns: 남은 옛 열 이름을 소문자 밑줄 이름으로 바꾸기
-- up1 파일이 바꾸지 않은 22개 표의 열 47개를 지금 코드가 쓰는 이름으로 바꾼다
-- 앞에서 만든 표가 있어야 하므로 up1 파일과 나눠 둔다
-- up1 과 up2 파일을 먼저 실행해야 한다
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
