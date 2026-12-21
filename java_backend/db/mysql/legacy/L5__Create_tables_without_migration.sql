-- =====================================================================================
-- 마이그레이션 파일이 없는 표 만들기
-- 프로젝트: Health_mr
-- 설명: 새 DB 에서는 앱이 처음 뜰 때 이 표들이 만들어졌다 예전 DB 에는 없다
--       표 정의는 현재 코드에서 뽑은 MySQL 정의를 그대로 옮겼다
--       이미 있으면 넘어간다 외래 키와 중복 금지는 L6 과 L7 에서 따로 건다
--       leave 는 MySQL 이 따로 쓰는 낱말이라 이름을 따옴표로 감싼다
--       정규 파일 V1 부터 V27 이 만드는 표는 여기서 만들지 않는다
-- =====================================================================================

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
