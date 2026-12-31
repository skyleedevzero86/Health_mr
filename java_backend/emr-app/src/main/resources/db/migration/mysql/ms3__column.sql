-- =============================================================================
-- column: 열과 제약과 색인
-- -----
-- 목적
-- - 색인과 중복 금지와 외래 키를 한 파일에 모은다
-- - 표를 만든 뒤에 열을 더하거나 바꿀 때도 이 파일에 적는다
-- 대상
-- - MySQL
-- 주의
-- - 새 데이터베이스는 setting create column comment insert select 순서로 실행한다
-- - 이미 반영된 데이터베이스에는 이 묶음을 다시 실행하지 않는다
-- - 구조가 바뀌면 번호를 붙인 새 파일을 만들지 않고 이 묶음 안에서 고친다
-- =============================================================================

-- 색인과 중복 금지

-- 공통 기록과 인증
-- ---
-- audit_log: 환자 조회와 변경을 남기는 기록
-- ---
CREATE INDEX idx_audit_log_entity_created ON audit_log (entity_type, entity_id, created_at);

-- ---
-- token_revocation: 토큰 폐기 기록
-- ---
CREATE INDEX idx_token_revocation_expires ON token_revocation (expires_at_ms);

-- ---
-- notification: 업무 알림
-- ---
CREATE UNIQUE INDEX uk_notification_recipient_dedupe ON notification (recipient_user_id, dedupe_key);
CREATE INDEX idx_notification_recipient ON notification (intt_cd, recipient_user_id, read_at, created_at);

-- ---
-- unhandled_notification: 받을 직원이 없거나 보내지 못한 업무 알림
-- ---
CREATE UNIQUE INDEX uk_unhandled_notification_dedupe ON unhandled_notification (intt_cd, dedupe_key);
CREATE INDEX idx_unhandled_notification_open ON unhandled_notification (resolved_at, intt_cd, created_at);

-- 병원과 직원
-- ---
-- institution: 병원
-- ---
CREATE UNIQUE INDEX UKao10a1v60ch59w2dmr2eplxd0 ON institution (institution_code);

-- ---
-- department: 진료과와 부서
-- ---
CREATE UNIQUE INDEX UK6uqdmmj6yjsbfoqqwkjjmi9lb ON department (department_code);
CREATE UNIQUE INDEX UKfufuqsks3emu2gjg4e2f4p5t8 ON department (department_name);
CREATE UNIQUE INDEX UK7q3h29egvxaivuwoj4rwtegry ON department (department_eng_name);

-- ---
-- user: 직원 계정
-- ---
CREATE UNIQUE INDEX UKn9yrqormvvn9yuiiq4l6cn7ed ON user (login_id);
CREATE UNIQUE INDEX uk_user_institution_employee ON user (intt_cd, employee_no);
CREATE INDEX FK81854fwwtaykhdahajetsfuqd ON user (department_id);

-- ---
-- user_institution: 직원이 속한 병원
-- ---
CREATE UNIQUE INDEX UKnkq2vf73h0dijh9uktc25qco9 ON user_institution (user_id, institution_id);
CREATE INDEX FKi6l3v976rmjvuk7ywlwak95ku ON user_institution (institution_id);

-- ---
-- institution_department: 병원마다 쓰는 부서
-- ---
CREATE UNIQUE INDEX uk_institution_department ON institution_department (institution_id, department_id);
CREATE INDEX idx_institution_department_department ON institution_department (department_id);

-- ---
-- employment_history: 직원 재직 이력
-- ---
CREATE INDEX idx_emp_hist_user_seq ON employment_history (user_id, tenure_sequence);
CREATE INDEX idx_emp_hist_intt_emp_no ON employment_history (intt_cd, employee_no);
CREATE INDEX FKefdaf76hspx40fwary28wy4lx ON employment_history (department_id);

-- ---
-- account_suspension: 직원 정지 기록
-- ---
CREATE UNIQUE INDEX uk_account_suspension_active ON account_suspension (active_owner);
CREATE INDEX idx_account_suspension_list ON account_suspension (intt_cd, suspended_at);
CREATE INDEX idx_account_suspension_user ON account_suspension (user_id);

-- ---
-- user_activity_log: 직원 활동 기록
-- ---
CREATE INDEX FKfpiyp2jwuav16fleas03l46fm ON user_activity_log (user_id);

-- 환자
-- ---
-- patient: 환자
-- ---
CREATE UNIQUE INDEX uk_patient_rrn_hmac ON patient (rrn_hmac);
CREATE INDEX idx_patient_tel_hmac ON patient (tel_hmac);
CREATE INDEX idx_patient_email_hmac ON patient (email_hmac);

-- 접수와 예약과 진료
-- ---
-- reservation: 예약
-- ---
CREATE INDEX FKekmyh46tigoiqlec17oe5l23h ON reservation (patient_no);
CREATE INDEX FKmd1o0lcj5omyidxn6fqwqrd9s ON reservation (user_id);

-- ---
-- check_in: 접수
-- ---
CREATE UNIQUE INDEX uk_checkin_patient_day_dept ON check_in (patient_no, checkin_day, department_id, dup_slot);
CREATE UNIQUE INDEX uk_checkin_reservation ON check_in (reservation_id, dup_slot);
CREATE INDEX FKpe1986uqgrmkodwbvjyavw8au ON check_in (department_id);
CREATE INDEX FKaxoiynksis21wjhy0ujxfyvqm ON check_in (user_id);
CREATE INDEX idx_check_in_status_date ON check_in (check_in_status, check_in_date);

-- ---
-- treatments: 진료
-- ---
CREATE UNIQUE INDEX UKga1450pc9hqx67kadmauviu82 ON treatments (check_in_id);
CREATE INDEX FK7so82cbb0v5mle1xlm6nheyfo ON treatments (department_id);
CREATE INDEX FK5ns8q0hc8k83ypbpyy4mfr3oa ON treatments (patient_no);
CREATE INDEX FK9rjxdm2lr6p8brdedaywqtdtp ON treatments (treatment_doc);
CREATE INDEX idx_treatments_status_date ON treatments (treatment_status, treatment_date);

-- ---
-- out_treatments: 외래 진료
-- ---
CREATE INDEX FK1w8yxvhkovua7hlox127s8uxo ON out_treatments (check_in_id);
CREATE INDEX FK64qetmfdc1mxpaofewgsks2on ON out_treatments (pre_treatment_id);

-- ---
-- in_treatments: 입원 진료
-- ---
CREATE INDEX FKoauvw5hnf5y4p9ytd2a3d4cf1 ON in_treatments (check_in_id);

-- ---
-- emergency_treatments: 응급 진료
-- ---
CREATE INDEX FKdjf0w5ivjlq8cuef5vi990xrk ON emergency_treatments (check_in_id);

-- ---
-- doctor_treatment: 의사 진료 시간
-- ---
CREATE INDEX FK8nbe9609nhw0ydo4o2ufxl3k4 ON doctor_treatment (patient_no);
CREATE INDEX FKsphruhgw44jt9xu879aa1dv7o ON doctor_treatment (user_id);

-- ---
-- prescription: 처방
-- ---
CREATE INDEX FKcv6gatfgvd7k18e3dbrftdwhl ON prescription (patient_no);
CREATE INDEX FKgimxe1uknk44eeuphntby8qno ON prescription (prescription_doc);
CREATE INDEX FKrw7fg34ngd17x4ia45fomog3w ON prescription (treatment_id);
CREATE INDEX idx_prescription_prescription_date ON prescription (prescription_date);

-- ---
-- prescription_item: 처방 약품
-- ---
CREATE INDEX FKd4oj5tp5ed42niwdobti96fyg ON prescription_item (prescription_id);

-- ---
-- medical_type: 진료 구분
-- ---
CREATE UNIQUE INDEX UKd0aybqby22r3k8s56yoqwm0yt ON medical_type (medical_type_code);
CREATE UNIQUE INDEX UK97i955ybngyr9wrja5i2xy4sb ON medical_type (medical_type_name);

-- ---
-- medical_procedure_code_statistics: 진료 행위 코드 통계
-- ---
CREATE UNIQUE INDEX uk_procedure_year_institution ON medical_procedure_code_statistics (procedure_code, treatment_year, institution_type);
CREATE INDEX idx_procedure_code ON medical_procedure_code_statistics (procedure_code);
CREATE INDEX idx_procedure_treatment_year ON medical_procedure_code_statistics (treatment_year);
CREATE INDEX idx_procedure_institution_type ON medical_procedure_code_statistics (institution_type);
CREATE INDEX idx_procedure_code_year ON medical_procedure_code_statistics (procedure_code, treatment_year);

-- ---
-- treatment_department_statistics: 진료과별 진료 통계
-- ---
CREATE UNIQUE INDEX uk_year_region_department ON treatment_department_statistics (statistics_year, region_code, department_name);
CREATE INDEX idx_dept_statistics_year ON treatment_department_statistics (statistics_year);
CREATE INDEX idx_dept_department_name ON treatment_department_statistics (department_name);
CREATE INDEX idx_dept_region_code ON treatment_department_statistics (region_code);
CREATE INDEX idx_dept_year_department ON treatment_department_statistics (statistics_year, department_name);
CREATE INDEX idx_dept_year_region ON treatment_department_statistics (statistics_year, region_code);

-- ---
-- inpatient_statistics: 입원 통계
-- ---
CREATE INDEX idx_inpatient_statistics_year ON inpatient_statistics (statistics_year);
CREATE INDEX idx_inpatient_institution_type ON inpatient_statistics (institution_type);
CREATE INDEX idx_inpatient_region_code ON inpatient_statistics (region_code);
CREATE INDEX idx_inpatient_year_region ON inpatient_statistics (statistics_year, region_code);

-- ---
-- kcd_code: 질병 분류 코드
-- ---
CREATE UNIQUE INDEX UKompcpl5ui71qrsb6dqvtwdhoo ON kcd_code (code);
CREATE INDEX idx_kcd_code ON kcd_code (code);
CREATE INDEX idx_kcd_name_korean ON kcd_code (name_korean);

-- ---
-- dur_contraindication: 함께 쓰면 안 되는 약품 쌍
-- ---
CREATE INDEX idx_dur_contraindication_a_b ON dur_contraindication (product_code_a, product_code_b);
CREATE INDEX idx_dur_contraindication_b ON dur_contraindication (product_code_b);

-- ---
-- drug_code_mapping: 품목기준코드와 제품코드 연결
-- ---
CREATE UNIQUE INDEX uk_drug_code_mapping_pair ON drug_code_mapping (item_seq, product_code);
CREATE INDEX idx_drug_code_mapping_product ON drug_code_mapping (product_code);

-- 담당 배정
-- ---
-- doctor_nurse: 의사별 담당 간호사
-- ---
CREATE UNIQUE INDEX uk_doctor_nurse ON doctor_nurse (intt_cd, doctor_id, nurse_id);

-- ---
-- check_in_rejection: 의사가 배정을 거절한 기록
-- ---
CREATE UNIQUE INDEX uk_check_in_rejection ON check_in_rejection (check_in_id, user_id);

-- ---
-- check_in_assignment_history: 환자 배정 이력
-- ---
CREATE INDEX idx_assignment_history_check_in ON check_in_assignment_history (check_in_id);

-- ---
-- check_in_reassign_grant: 환자 다시 배정 권한
-- ---
CREATE UNIQUE INDEX uk_check_in_reassign_grant_active ON check_in_reassign_grant (intt_cd, user_id, active_marker);

-- ---
-- work_task: 업무 배정
-- ---
CREATE UNIQUE INDEX uk_work_task_open_ref ON work_task (intt_cd, open_ref_key);
CREATE INDEX idx_work_task_status ON work_task (intt_cd, status, priority, due_at);
CREATE INDEX idx_work_task_assignee ON work_task (intt_cd, assignee_user_id, status);
CREATE INDEX idx_work_task_department ON work_task (intt_cd, department_id, status);

-- ---
-- work_task_history: 업무 변경 이력
-- ---
CREATE INDEX idx_work_task_history_task ON work_task_history (task_id, created_at);

-- 동의서와 문서
-- ---
-- medical_documents: 의료 문서
-- ---
CREATE INDEX idx_medical_documents_patient ON medical_documents (patient_no);
CREATE INDEX idx_medical_documents_institution ON medical_documents (intt_cd, document_id);

-- ---
-- document_versions: 의료 문서 버전
-- ---
CREATE UNIQUE INDEX uk_document_version ON document_versions (document_id, version_no);
CREATE UNIQUE INDEX uk_document_object_key ON document_versions (object_key);

-- ---
-- consent_templates: 전자동의서 양식
-- ---
CREATE UNIQUE INDEX uk_consent_template_code_version ON consent_templates (template_code, version_no);

-- ---
-- consent_instances: 전자동의서 발행
-- ---
CREATE INDEX idx_consent_instances_patient ON consent_instances (patient_no, issued_at);
CREATE INDEX idx_consent_instances_corrects ON consent_instances (corrects_consent_id);

-- ---
-- consent_signatures: 전자동의서 서명
-- ---
CREATE UNIQUE INDEX uk_consent_signatures_consent ON consent_signatures (consent_id);

-- ---
-- staff_signature: 직원 서명
-- ---
CREATE UNIQUE INDEX uk_staff_signature_version ON staff_signature (intt_cd, user_id, version_no);
CREATE UNIQUE INDEX uk_staff_signature_active ON staff_signature (active_owner);
CREATE UNIQUE INDEX uk_staff_signature_object ON staff_signature (object_key);
CREATE INDEX idx_staff_signature_user ON staff_signature (user_id);

-- ---
-- medical_license: 의료인의 면허
-- ---
CREATE UNIQUE INDEX uk_medical_license_number ON medical_license (license_kind, license_number);
CREATE UNIQUE INDEX uk_medical_license_professional ON medical_license (professional_id, license_kind);

-- ---
-- professional_account: 의료인과 로그인 계정의 연결
-- ---
CREATE UNIQUE INDEX uk_professional_account_active ON professional_account (active_user);
CREATE INDEX idx_professional_account_professional ON professional_account (professional_id);
CREATE INDEX idx_professional_account_user ON professional_account (user_id);
CREATE INDEX idx_professional_account_list ON professional_account (link_status, link_id);

-- ---
-- medical_opinion: 의사소견서
-- ---
CREATE INDEX idx_medical_opinion_treatment ON medical_opinion (treatment_id);
CREATE INDEX idx_medical_opinion_patient ON medical_opinion (patient_no);
CREATE INDEX idx_medical_opinion_doctor ON medical_opinion (doctor_id);

-- ---
-- visit_confirmation: 진료확인서 발급 대상
-- ---
CREATE INDEX idx_visit_confirmation_patient ON visit_confirmation (intt_cd, patient_no);

-- ---
-- signed_document: 서명한 의료 문서
-- ---
CREATE UNIQUE INDEX uk_signed_document_version ON signed_document (intt_cd, document_kind, source_id, version_no);
CREATE UNIQUE INDEX uk_signed_document_active ON signed_document (active_source);
CREATE INDEX idx_signed_document_patient ON signed_document (patient_no);
CREATE INDEX idx_signed_document_signature ON signed_document (signature_id);
CREATE INDEX idx_signed_document_signer ON signed_document (signer_id);

-- ---
-- signed_document_file: 서명한 의료 문서 파일
-- ---
CREATE UNIQUE INDEX uk_signed_document_file_format ON signed_document_file (signed_id, file_format);
CREATE UNIQUE INDEX uk_signed_document_file_object ON signed_document_file (object_key);

-- ---
-- diagnosis_certificate: 진단서
-- ---
CREATE UNIQUE INDEX uk_diagnosis_certificate_institution_number ON diagnosis_certificate (intt_cd, certificate_number);
CREATE INDEX FKr7j2fu6k78mpqt4yqar4ehw1 ON diagnosis_certificate (doctor_id);
CREATE INDEX FKjaelg80ib73kb8n10ngco1hyr ON diagnosis_certificate (kcd_code_id);
CREATE INDEX FK5nhoh1rxdctirf26x5sqx7ox6 ON diagnosis_certificate (patient_id);

-- 수납과 권한
-- ---
-- contract_relay: 환자와 계약처 연결
-- ---
CREATE INDEX FKe3tois5s1rbid489f2iyml7wd ON contract_relay (contract_code);
CREATE INDEX FKapn8o9uwkdwbcusakunotjelq ON contract_relay (patient_no);

-- ---
-- medical_fee: 진료비 항목
-- ---
CREATE INDEX FK6y4ajhe9qxu8vk56d0p46tk0p ON medical_fee (medical_type_id);
CREATE INDEX FKdkl77itksc7bc21l3h0xlv27q ON medical_fee (treatment_id);
CREATE UNIQUE INDEX uk_medical_fee_treatment_type ON medical_fee (treatment_id, medical_type_id);

-- ---
-- payment: 수납
-- ---
CREATE UNIQUE INDEX UKc32eue4k2g6bmou77owo22d61 ON payment (treatment_id);
CREATE INDEX FKkf01rtucjxg53s3ey0n1jfgg ON payment (patient_no);
CREATE INDEX idx_payment_payment_date ON payment (payment_date);
CREATE INDEX idx_payment_status_date ON payment (payment_status, payment_date);
CREATE INDEX idx_payment_created_date ON payment (created_date);

-- ---
-- payment_transaction: 실제로 받은 돈과 돌려준 돈
-- ---
CREATE UNIQUE INDEX uk_payment_transaction_request ON payment_transaction (payment_id, request_key);
CREATE INDEX idx_payment_transaction_created_at ON payment_transaction (created_at);

-- ---
-- statistics_result_use: 수납 통계 결과를 읽는 중이라는 표시
-- ---
CREATE INDEX idx_statistics_result_use_result ON statistics_result_use (result_no);

-- ---
-- payment_recovery_attempt: 결제 복구 시도 기록
-- ---
CREATE INDEX idx_payment_recovery_attempt_institution ON payment_recovery_attempt (intt_cd, attempts);

-- ---
-- payment_recalculation_issue: 다시 계산하지 못한 수납
-- ---
CREATE UNIQUE INDEX uk_payment_recalculation_issue_payment ON payment_recalculation_issue (payment_id);

-- ---
-- certificate_fee: 제증명 수수료
-- ---
CREATE UNIQUE INDEX uk_certificate_fee_active ON certificate_fee (active_key);
CREATE UNIQUE INDEX uk_certificate_fee_approval ON certificate_fee (approval_key);
CREATE INDEX idx_certificate_fee_certificate ON certificate_fee (intt_cd, doc_type, certificate_id);
CREATE INDEX idx_certificate_fee_patient ON certificate_fee (intt_cd, patient_no);
CREATE INDEX idx_certificate_fee_refund ON certificate_fee (intt_cd, status, refund_required);

-- ---
-- parking_exemption_pass: 주차 면제권
-- ---
CREATE UNIQUE INDEX uk_pass_source_once ON parking_exemption_pass (source_once_key);
CREATE UNIQUE INDEX uk_pass_patient_day ON parking_exemption_pass (active_patient_day_key);
CREATE UNIQUE INDEX uk_pass_vehicle_day ON parking_exemption_pass (active_vehicle_day_key);
CREATE INDEX idx_pass_institution_date ON parking_exemption_pass (intt_cd, pass_date, pass_id);
CREATE INDEX idx_pass_certificate ON parking_exemption_pass (intt_cd, certificate_id);
CREATE INDEX idx_pass_status_closed ON parking_exemption_pass (status, closed_at);

-- ---
-- parking_exemption_incident: 주차 면제권 이상 처리 기록
-- ---
CREATE UNIQUE INDEX uk_parking_incident_pass_type ON parking_exemption_incident (pass_id, incident_type);
CREATE INDEX idx_parking_incident_institution ON parking_exemption_incident (intt_cd, created_at);

-- ---
-- finance_permission_grant: 업무 권한 부여
-- ---
CREATE UNIQUE INDEX uk_finance_permission_grant_active ON finance_permission_grant (intt_cd, user_id, permission, active_marker);

-- ---
-- finance_permission_denial: 업무 권한 거부 기록
-- ---
CREATE UNIQUE INDEX uk_finance_permission_denial_day ON finance_permission_denial (intt_cd, user_id, permission, denied_on);

-- 검사와 장비
-- ---
-- examination: 검사 종류
-- ---
CREATE INDEX FKsnq4rlhvf4ko40qp01fs8lsqi ON examination (equipment_id);

-- ---
-- examination_schedule: 검사 일정
-- ---
CREATE INDEX FK2s865hw5ex89jpvgjorhoug03 ON examination_schedule (examination_id);
CREATE INDEX FK10nitb5xkua0qrnalxacxq3uf ON examination_schedule (patient_no);
CREATE INDEX FKcyytiid5bdu08n2ir2jrud2s0 ON examination_schedule (treatment_id);
CREATE INDEX FKf08vpsr1seil4acgi1ug4ety4 ON examination_schedule (user_id);

-- ---
-- examination_result: 검사 결과
-- ---
CREATE INDEX FKm2cjw80r26x6miksogovkxi0p ON examination_result (examination_id);
CREATE INDEX FK5vl75636kah5b4yx795ng3qg2 ON examination_result (patient_no);
CREATE INDEX FKiwqmfk7sl4b2624y56e255xd4 ON examination_result (treatment_id);

-- ---
-- examination_journal: 검사 일지
-- ---
CREATE INDEX FKcpbdpkhs7uiwj03pm2cveg5oj ON examination_journal (equipment_id);
CREATE INDEX FK9rmndteq9rufi8wm4xjp35rtu ON examination_journal (examination_id);
CREATE INDEX FK6a9qh4buj62hm6tg4it4d0892 ON examination_journal (patient_no);
CREATE INDEX FK5u6j9ewpdl328d734kaly35rf ON examination_journal (treatment_id);
CREATE INDEX FKcwie6du093pvi9iq11al0p5au ON examination_journal (user_id);

-- ---
-- blood_bank: 혈액형 기록
-- ---
CREATE INDEX FKbjsqcyi6jj070d4d9muttllot ON blood_bank (examination_id);
CREATE INDEX FKkb7eyj6ln4jhhvylrsgr4pyqr ON blood_bank (patient_no);
CREATE INDEX FKm83dshh3xejc5mfqno7foulf4 ON blood_bank (treatment_id);
CREATE INDEX FK4ylq3cht0criaw1pk1nnu26nf ON blood_bank (user_id);

-- ---
-- equipment_integration: 장비 연동 설정
-- ---
CREATE UNIQUE INDEX UK4urq3s58uw4n8g3riq6tjn5dt ON equipment_integration (equipment_id);

-- ---
-- equipment_journal: 장비 일지
-- ---
CREATE INDEX FKjwo48yqjudkv4anu35loaalh9 ON equipment_journal (equipment_id);
CREATE INDEX FK2erkv3051fwrd0s9vfh28gvot ON equipment_journal (user_id);

-- ---
-- hl7_inbound_messages: HL7 수신 메시지 기록
-- ---
CREATE UNIQUE INDEX uk_hl7_inbound_sender_control ON hl7_inbound_messages (sending_app, sending_facility, control_id);

-- ---
-- health_checkup_institution: 건강검진 기관
-- ---
CREATE INDEX idx_health_checkup_region_code ON health_checkup_institution (region_code);
CREATE INDEX idx_health_checkup_institution_type ON health_checkup_institution (institution_type);
CREATE INDEX idx_health_checkup_institution_name ON health_checkup_institution (institution_name);
CREATE INDEX idx_health_checkup_is_active ON health_checkup_institution (is_active);
CREATE INDEX idx_health_checkup_region_type ON health_checkup_institution (region_code, institution_type);

-- 장애 정보
-- ---
-- disability: 환자 장애 정보
-- ---
CREATE UNIQUE INDEX UK5bysuddc1eojkkptxic3vrxuv ON disability (patient_no);

-- ---
-- disability_care_institution: 장애인 진료 기관
-- ---
CREATE INDEX idx_disability_service_type ON disability_care_institution (service_type);
CREATE INDEX idx_disability_sido ON disability_care_institution (sido);
CREATE INDEX idx_disability_institution_type ON disability_care_institution (institution_type);
CREATE INDEX idx_disability_is_active ON disability_care_institution (is_active);

-- 게시판과 쪽지
-- ---
-- board: 게시글
-- ---
CREATE INDEX FKakvnj21eqix1oy71av9ap0hwg ON board (user_id);
CREATE INDEX FKeel97uw4feoqigv3w25n1x5nn ON board (department_id);

-- ---
-- board_comment: 게시글 댓글
-- ---
CREATE INDEX FKmlkjkq3aldor93fbx9mgxh7l0 ON board_comment (user_id);
CREATE INDEX FK6eod6wn0w7t6hlfcy7d91ov44 ON board_comment (board_id);
CREATE INDEX FKokdunlbfhkll4rnbdmxtmugv1 ON board_comment (parent_comment_id);

-- ---
-- board_file: 게시글 첨부 파일
-- ---
CREATE INDEX FK1wy6v93ss2oh9i6wu2427oo0j ON board_file (board_id);

-- ---
-- board_hashtag: 게시글 해시태그
-- ---
CREATE INDEX FKovqpfvj7ar9ijh3mkvfvkvxf4 ON board_hashtag (board_id);

-- ---
-- board_like: 게시글 좋아요
-- ---
CREATE UNIQUE INDEX UKkig52r4midoh5pemkoyh72pn0 ON board_like (board_id, user_id);
CREATE INDEX FKbf3jq2yt1e8vwpxiwqh8ocha1 ON board_like (user_id);

-- ---
-- board_view: 게시글 조회 기록
-- ---
CREATE UNIQUE INDEX UK2ehmk3h4umkqyst6efk23nh0a ON board_view (board_id, user_id);
CREATE INDEX FKacr7uth0oixjdh1k6avhscoyp ON board_view (user_id);

-- ---
-- message: 쪽지
-- ---
CREATE INDEX FK6xky3htk2s2t2o8xfq1hc6o9a ON message (receiver_id);
CREATE INDEX FKpnecpqicsirhqwixgbj4rbjck ON message (sender_id);

-- ---
-- message_read: 쪽지 읽음 기록
-- ---
CREATE INDEX FKf080n9efdf78r4ojj60twjlob ON message_read (message_id);
CREATE INDEX FKeol4i2w4le95c4ia36quo1djv ON message_read (user_id);

-- 근태와 일정
-- ---
-- attendance: 근태
-- ---
CREATE INDEX FKf6wfdcw5r8e516kool3ga66s2 ON attendance (user_id);
CREATE INDEX idx_attendance_latest ON attendance (intt_cd, user_id, attendance_type, attendance_time);

-- ---
-- leave: 휴가
-- ---
CREATE INDEX FKl98y9s9e445y1f0l0l4lo36fa ON `leave` (user_id);

-- ---
-- leave_history: 휴진 처리 이력
-- ---
CREATE INDEX idx_leave_history_leave ON leave_history (leave_id);

-- ---
-- recess: 휴진
-- ---
CREATE INDEX FK8fyelyx2ysgmh8iswq18p3xu3 ON recess (user_id);

-- ---
-- holiday: 공휴일은 병원 코드가 비어 있고 병원 휴진은 병원마다 하루에 하나
-- ---
CREATE UNIQUE INDEX uk_holiday_owner ON holiday (holiday_date, (COALESCE(intt_cd, '')));

-- ---
-- work_schedule: 내 일정
-- ---
CREATE INDEX idx_work_schedule_owner ON work_schedule (intt_cd, user_id, start_at);

-- 교육과 설문
-- ---
-- education_course: 교육 과정
-- ---
CREATE INDEX idx_education_course_institution ON education_course (intt_cd, due_date);

-- ---
-- education_record: 교육 이수 기록
-- ---
CREATE UNIQUE INDEX uk_education_record_course_user ON education_record (course_id, user_id);
CREATE INDEX idx_education_record_institution_status ON education_record (intt_cd, status);

-- ---
-- survey: 설문
-- ---
CREATE INDEX idx_survey_search ON survey (intt_cd, survey_type, status);

-- ---
-- survey_question: 설문 문항
-- ---
CREATE UNIQUE INDEX uk_survey_question_order ON survey_question (survey_id, sort_no);

-- ---
-- survey_choice: 객관식 문항의 선택지
-- ---
CREATE UNIQUE INDEX uk_survey_choice_order ON survey_choice (question_id, sort_no);

-- ---
-- survey_target: 설문 대상
-- ---
CREATE UNIQUE INDEX uk_survey_target ON survey_target (survey_id, target_ref);
CREATE INDEX idx_survey_target_assignee ON survey_target (intt_cd, assignee_user_id, status);
CREATE INDEX idx_survey_target_ref ON survey_target (intt_cd, target_ref, status);

-- ---
-- survey_answer: 설문 응답
-- ---
CREATE UNIQUE INDEX uk_survey_answer ON survey_answer (target_id, question_id, choice_no);
CREATE INDEX idx_survey_answer_survey ON survey_answer (intt_cd, survey_id, question_id);

-- ---
-- survey_manager_grant: 예전 설문 관리 권한
-- ---
CREATE UNIQUE INDEX uk_survey_manager_active ON survey_manager_grant (intt_cd, user_id, active_marker);

-- 즐겨찾기
-- ---
-- shared_favorite: 병원이 함께 쓰는 즐겨찾기
-- ---
CREATE UNIQUE INDEX uk_shared_favorite_menu ON shared_favorite (intt_cd, role_type, menu_key);

-- ---
-- work_site: 업무 사이트
-- ---
CREATE INDEX idx_work_site_institution ON work_site (intt_cd, site_id);

-- 인공지능 운영
-- ---
-- ai_call_record: AI 호출 기록
-- ---
CREATE INDEX idx_ai_call_record_status_created ON ai_call_record (status, created_at);
CREATE INDEX idx_ai_call_record_created ON ai_call_record (created_at);

-- ---
-- ai_job_run: AI 작업 실행 기록
-- ---
CREATE UNIQUE INDEX uk_ai_job_run_job_window ON ai_job_run (job_name, window_key);

-- ---
-- ai_review_item: 데이터 점검 결과
-- ---
CREATE UNIQUE INDEX uk_ai_review_item_rule_target ON ai_review_item (rule_code, target_type, target_id);
CREATE INDEX idx_ai_review_item_status ON ai_review_item (status, created_at);

-- 외래 키

-- 공통 기록과 인증

-- 병원과 직원
-- ---
-- user_foreign_key: 직원 계정 연결
-- ---
ALTER TABLE user
    ADD CONSTRAINT FK81854fwwtaykhdahajetsfuqd FOREIGN KEY (department_id) REFERENCES department (id);

-- ---
-- user_institution_foreign_key: 직원이 속한 병원 연결
-- ---
ALTER TABLE user_institution
    ADD CONSTRAINT FKi6l3v976rmjvuk7ywlwak95ku FOREIGN KEY (institution_id) REFERENCES institution (institution_id);
ALTER TABLE user_institution
    ADD CONSTRAINT FKnlnclgpmfkav30vqkxw6ogiq6 FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- institution_department_foreign_key: 병원마다 쓰는 부서 연결
-- ---
ALTER TABLE institution_department
    ADD CONSTRAINT fk_institution_department_institution FOREIGN KEY (institution_id) REFERENCES institution (institution_id);
ALTER TABLE institution_department
    ADD CONSTRAINT fk_institution_department_department FOREIGN KEY (department_id) REFERENCES department (id);

-- ---
-- employment_history_foreign_key: 직원 재직 이력 연결
-- ---
ALTER TABLE employment_history
    ADD CONSTRAINT FKefdaf76hspx40fwary28wy4lx FOREIGN KEY (department_id) REFERENCES department (id);
ALTER TABLE employment_history
    ADD CONSTRAINT FKh34rxitnvwfdm3dwup0ocjejl FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- account_suspension_foreign_key: 직원 정지 기록 연결
-- ---
ALTER TABLE account_suspension
    ADD CONSTRAINT fk_account_suspension_user FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- user_activity_log_foreign_key: 직원 활동 기록 연결
-- ---
ALTER TABLE user_activity_log
    ADD CONSTRAINT FKfpiyp2jwuav16fleas03l46fm FOREIGN KEY (user_id) REFERENCES user (id);

-- 환자

-- 접수와 예약과 진료
-- ---
-- reservation_foreign_key: 예약 연결
-- ---
ALTER TABLE reservation
    ADD CONSTRAINT FKekmyh46tigoiqlec17oe5l23h FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE reservation
    ADD CONSTRAINT FKmd1o0lcj5omyidxn6fqwqrd9s FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- check_in_foreign_key: 접수 연결
-- ---
ALTER TABLE check_in
    ADD CONSTRAINT fk_check_in_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id);
ALTER TABLE check_in
    ADD CONSTRAINT FKaxoiynksis21wjhy0ujxfyvqm FOREIGN KEY (user_id) REFERENCES user (id);
ALTER TABLE check_in
    ADD CONSTRAINT FKd4vt6jhpk1t3g598xulyjnauc FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE check_in
    ADD CONSTRAINT FKpe1986uqgrmkodwbvjyavw8au FOREIGN KEY (department_id) REFERENCES department (id);

-- ---
-- treatments_foreign_key: 진료 연결
-- ---
ALTER TABLE treatments
    ADD CONSTRAINT FK5ns8q0hc8k83ypbpyy4mfr3oa FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE treatments
    ADD CONSTRAINT FK7so82cbb0v5mle1xlm6nheyfo FOREIGN KEY (department_id) REFERENCES department (id);
ALTER TABLE treatments
    ADD CONSTRAINT FK9rjxdm2lr6p8brdedaywqtdtp FOREIGN KEY (treatment_doc) REFERENCES user (id);
ALTER TABLE treatments
    ADD CONSTRAINT FKq22wj1fi9f7a5m4rhvg6p9x43 FOREIGN KEY (check_in_id) REFERENCES check_in (check_in_id);

-- ---
-- out_treatments_foreign_key: 외래 진료 연결
-- ---
ALTER TABLE out_treatments
    ADD CONSTRAINT FK1w8yxvhkovua7hlox127s8uxo FOREIGN KEY (check_in_id) REFERENCES check_in (check_in_id);
ALTER TABLE out_treatments
    ADD CONSTRAINT FK64qetmfdc1mxpaofewgsks2on FOREIGN KEY (pre_treatment_id) REFERENCES out_treatments (treatment_id);
ALTER TABLE out_treatments
    ADD CONSTRAINT FKsw0d7lw5vpx3f40c67sooe5ck FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);

-- ---
-- in_treatments_foreign_key: 입원 진료 연결
-- ---
ALTER TABLE in_treatments
    ADD CONSTRAINT FK5aqxsqa35nhu6l1yc8fy9ivsi FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);
ALTER TABLE in_treatments
    ADD CONSTRAINT FKoauvw5hnf5y4p9ytd2a3d4cf1 FOREIGN KEY (check_in_id) REFERENCES check_in (check_in_id);

-- ---
-- emergency_treatments_foreign_key: 응급 진료 연결
-- ---
ALTER TABLE emergency_treatments
    ADD CONSTRAINT FKdjf0w5ivjlq8cuef5vi990xrk FOREIGN KEY (check_in_id) REFERENCES check_in (check_in_id);
ALTER TABLE emergency_treatments
    ADD CONSTRAINT FKteonfqx26gg5j6p2t637llbo2 FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);

-- ---
-- doctor_treatment_foreign_key: 의사 진료 시간 연결
-- ---
ALTER TABLE doctor_treatment
    ADD CONSTRAINT FK8nbe9609nhw0ydo4o2ufxl3k4 FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE doctor_treatment
    ADD CONSTRAINT FKsphruhgw44jt9xu879aa1dv7o FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- prescription_foreign_key: 처방 연결
-- ---
ALTER TABLE prescription
    ADD CONSTRAINT FKcv6gatfgvd7k18e3dbrftdwhl FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE prescription
    ADD CONSTRAINT FKgimxe1uknk44eeuphntby8qno FOREIGN KEY (prescription_doc) REFERENCES user (id);
ALTER TABLE prescription
    ADD CONSTRAINT FKrw7fg34ngd17x4ia45fomog3w FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);

-- ---
-- prescription_item_foreign_key: 처방 약품 연결
-- ---
ALTER TABLE prescription_item
    ADD CONSTRAINT FKd4oj5tp5ed42niwdobti96fyg FOREIGN KEY (prescription_id) REFERENCES prescription (prescription_id);

-- 담당 배정

-- 동의서와 문서
-- ---
-- document_versions_foreign_key: 의료 문서 버전 연결
-- ---
ALTER TABLE document_versions
    ADD CONSTRAINT fk_document_versions_document FOREIGN KEY (document_id) REFERENCES medical_documents (document_id);

-- ---
-- staff_signature_foreign_key: 직원 서명 연결
-- ---
ALTER TABLE staff_signature
    ADD CONSTRAINT fk_staff_signature_user FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- medical_professional_foreign_key: 의료인 연결
-- ---
ALTER TABLE medical_professional
    ADD CONSTRAINT fk_medical_professional_creator FOREIGN KEY (created_by) REFERENCES user (id);

-- ---
-- medical_license_foreign_key: 의료인의 면허 연결
-- ---
ALTER TABLE medical_license
    ADD CONSTRAINT fk_medical_license_professional FOREIGN KEY (professional_id) REFERENCES medical_professional (professional_id);
ALTER TABLE medical_license
    ADD CONSTRAINT fk_medical_license_verifier FOREIGN KEY (verified_by) REFERENCES user (id);

-- ---
-- professional_account_foreign_key: 의료인과 로그인 계정의 연결 연결
-- ---
ALTER TABLE professional_account
    ADD CONSTRAINT fk_professional_account_professional FOREIGN KEY (professional_id) REFERENCES medical_professional (professional_id);
ALTER TABLE professional_account
    ADD CONSTRAINT fk_professional_account_user FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- medical_opinion_foreign_key: 의사소견서 연결
-- ---
ALTER TABLE medical_opinion
    ADD CONSTRAINT fk_medical_opinion_treatment FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);
ALTER TABLE medical_opinion
    ADD CONSTRAINT fk_medical_opinion_doctor FOREIGN KEY (doctor_id) REFERENCES user (id);

-- ---
-- signed_document_foreign_key: 서명한 의료 문서 연결
-- ---
ALTER TABLE signed_document
    ADD CONSTRAINT fk_signed_document_signature FOREIGN KEY (signature_id) REFERENCES staff_signature (signature_id);
ALTER TABLE signed_document
    ADD CONSTRAINT fk_signed_document_signer FOREIGN KEY (signer_id) REFERENCES user (id);

-- ---
-- medical_document_foreign_key: 발급자와 진료확인서와 검사 확정 의사 연결
-- ---
ALTER TABLE signed_document
    ADD CONSTRAINT fk_signed_document_issuer FOREIGN KEY (issued_by) REFERENCES user (id);
ALTER TABLE visit_confirmation
    ADD CONSTRAINT fk_visit_confirmation_doctor FOREIGN KEY (doctor_id) REFERENCES user (id);
ALTER TABLE visit_confirmation
    ADD CONSTRAINT fk_visit_confirmation_creator FOREIGN KEY (created_by) REFERENCES user (id);
ALTER TABLE examination_result
    ADD CONSTRAINT fk_examination_result_confirmer FOREIGN KEY (confirmed_by) REFERENCES user (id);

-- ---
-- signed_document_file_foreign_key: 서명한 의료 문서 파일 연결
-- ---
ALTER TABLE signed_document_file
    ADD CONSTRAINT fk_signed_document_file_document FOREIGN KEY (signed_id) REFERENCES signed_document (signed_id);

-- ---
-- diagnosis_certificate_foreign_key: 진단서 연결
-- ---
ALTER TABLE diagnosis_certificate
    ADD CONSTRAINT FK5nhoh1rxdctirf26x5sqx7ox6 FOREIGN KEY (patient_id) REFERENCES patient (patient_no);
ALTER TABLE diagnosis_certificate
    ADD CONSTRAINT FKjaelg80ib73kb8n10ngco1hyr FOREIGN KEY (kcd_code_id) REFERENCES kcd_code (id);
ALTER TABLE diagnosis_certificate
    ADD CONSTRAINT FKr7j2fu6k78mpqt4yqar4ehw1 FOREIGN KEY (doctor_id) REFERENCES user (id);

-- 수납과 권한
-- ---
-- contract_relay_foreign_key: 환자와 계약처 연결 연결
-- ---
ALTER TABLE contract_relay
    ADD CONSTRAINT FKapn8o9uwkdwbcusakunotjelq FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE contract_relay
    ADD CONSTRAINT FKe3tois5s1rbid489f2iyml7wd FOREIGN KEY (contract_code) REFERENCES contract (contract_code);

-- ---
-- medical_fee_foreign_key: 진료비 항목 연결
-- ---
ALTER TABLE medical_fee
    ADD CONSTRAINT FK6y4ajhe9qxu8vk56d0p46tk0p FOREIGN KEY (medical_type_id) REFERENCES medical_type (medical_type_id);
ALTER TABLE medical_fee
    ADD CONSTRAINT FKdkl77itksc7bc21l3h0xlv27q FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);

-- ---
-- payment_foreign_key: 수납 연결
-- ---
ALTER TABLE payment
    ADD CONSTRAINT FK5vmmeh1clas6hixfrybf77hnu FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);
ALTER TABLE payment
    ADD CONSTRAINT FKkf01rtucjxg53s3ey0n1jfgg FOREIGN KEY (patient_no) REFERENCES patient (patient_no);

-- 검사와 장비
-- ---
-- examination_foreign_key: 검사 종류 연결
-- ---
ALTER TABLE examination
    ADD CONSTRAINT FKsnq4rlhvf4ko40qp01fs8lsqi FOREIGN KEY (equipment_id) REFERENCES equipment (equipment_id);

-- ---
-- examination_schedule_foreign_key: 검사 일정 연결
-- ---
ALTER TABLE examination_schedule
    ADD CONSTRAINT FK10nitb5xkua0qrnalxacxq3uf FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE examination_schedule
    ADD CONSTRAINT FK2s865hw5ex89jpvgjorhoug03 FOREIGN KEY (examination_id) REFERENCES examination (examination_id);
ALTER TABLE examination_schedule
    ADD CONSTRAINT FKcyytiid5bdu08n2ir2jrud2s0 FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);
ALTER TABLE examination_schedule
    ADD CONSTRAINT FKf08vpsr1seil4acgi1ug4ety4 FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- examination_result_foreign_key: 검사 결과 연결
-- ---
ALTER TABLE examination_result
    ADD CONSTRAINT FK5vl75636kah5b4yx795ng3qg2 FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE examination_result
    ADD CONSTRAINT FKiwqmfk7sl4b2624y56e255xd4 FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);
ALTER TABLE examination_result
    ADD CONSTRAINT FKm2cjw80r26x6miksogovkxi0p FOREIGN KEY (examination_id) REFERENCES examination (examination_id);

-- ---
-- examination_journal_foreign_key: 검사 일지 연결
-- ---
ALTER TABLE examination_journal
    ADD CONSTRAINT FK5u6j9ewpdl328d734kaly35rf FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);
ALTER TABLE examination_journal
    ADD CONSTRAINT FK6a9qh4buj62hm6tg4it4d0892 FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE examination_journal
    ADD CONSTRAINT FK9rmndteq9rufi8wm4xjp35rtu FOREIGN KEY (examination_id) REFERENCES examination (examination_id);
ALTER TABLE examination_journal
    ADD CONSTRAINT FKcpbdpkhs7uiwj03pm2cveg5oj FOREIGN KEY (equipment_id) REFERENCES equipment (equipment_id);
ALTER TABLE examination_journal
    ADD CONSTRAINT FKcwie6du093pvi9iq11al0p5au FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- blood_bank_foreign_key: 혈액형 기록 연결
-- ---
ALTER TABLE blood_bank
    ADD CONSTRAINT FK4ylq3cht0criaw1pk1nnu26nf FOREIGN KEY (user_id) REFERENCES user (id);
ALTER TABLE blood_bank
    ADD CONSTRAINT FKbjsqcyi6jj070d4d9muttllot FOREIGN KEY (examination_id) REFERENCES examination (examination_id);
ALTER TABLE blood_bank
    ADD CONSTRAINT FKkb7eyj6ln4jhhvylrsgr4pyqr FOREIGN KEY (patient_no) REFERENCES patient (patient_no);
ALTER TABLE blood_bank
    ADD CONSTRAINT FKm83dshh3xejc5mfqno7foulf4 FOREIGN KEY (treatment_id) REFERENCES treatments (treatment_id);

-- ---
-- equipment_integration_foreign_key: 장비 연동 설정 연결
-- ---
ALTER TABLE equipment_integration
    ADD CONSTRAINT FK99xjmr97n1p2sojxfcd8r2ml5 FOREIGN KEY (equipment_id) REFERENCES equipment (equipment_id);

-- ---
-- equipment_journal_foreign_key: 장비 일지 연결
-- ---
ALTER TABLE equipment_journal
    ADD CONSTRAINT FK2erkv3051fwrd0s9vfh28gvot FOREIGN KEY (user_id) REFERENCES user (id);
ALTER TABLE equipment_journal
    ADD CONSTRAINT FKjwo48yqjudkv4anu35loaalh9 FOREIGN KEY (equipment_id) REFERENCES equipment (equipment_id);

-- 장애 정보
-- ---
-- disability_foreign_key: 환자 장애 정보 연결
-- ---
ALTER TABLE disability
    ADD CONSTRAINT FK405qgotc7pyt8edq0o9tck4c0 FOREIGN KEY (patient_no) REFERENCES patient (patient_no);

-- 게시판과 쪽지
-- ---
-- board_foreign_key: 게시글 연결
-- ---
ALTER TABLE board
    ADD CONSTRAINT FKakvnj21eqix1oy71av9ap0hwg FOREIGN KEY (user_id) REFERENCES user (id);
ALTER TABLE board
    ADD CONSTRAINT FKeel97uw4feoqigv3w25n1x5nn FOREIGN KEY (department_id) REFERENCES department (id);

-- ---
-- board_comment_foreign_key: 게시글 댓글 연결
-- ---
ALTER TABLE board_comment
    ADD CONSTRAINT FK6eod6wn0w7t6hlfcy7d91ov44 FOREIGN KEY (board_id) REFERENCES board (board_id);
ALTER TABLE board_comment
    ADD CONSTRAINT FKmlkjkq3aldor93fbx9mgxh7l0 FOREIGN KEY (user_id) REFERENCES user (id);
ALTER TABLE board_comment
    ADD CONSTRAINT FKokdunlbfhkll4rnbdmxtmugv1 FOREIGN KEY (parent_comment_id) REFERENCES board_comment (comment_id);

-- ---
-- board_file_foreign_key: 게시글 첨부 파일 연결
-- ---
ALTER TABLE board_file
    ADD CONSTRAINT FK1wy6v93ss2oh9i6wu2427oo0j FOREIGN KEY (board_id) REFERENCES board (board_id);

-- ---
-- board_hashtag_foreign_key: 게시글 해시태그 연결
-- ---
ALTER TABLE board_hashtag
    ADD CONSTRAINT FKovqpfvj7ar9ijh3mkvfvkvxf4 FOREIGN KEY (board_id) REFERENCES board (board_id);

-- ---
-- board_like_foreign_key: 게시글 좋아요 연결
-- ---
ALTER TABLE board_like
    ADD CONSTRAINT FK3kd6t8lwcva1v1et2pxwjkf30 FOREIGN KEY (board_id) REFERENCES board (board_id);
ALTER TABLE board_like
    ADD CONSTRAINT FKbf3jq2yt1e8vwpxiwqh8ocha1 FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- board_view_foreign_key: 게시글 조회 기록 연결
-- ---
ALTER TABLE board_view
    ADD CONSTRAINT FK9gxsq9bo8qyih0ct9vh0j2p7y FOREIGN KEY (board_id) REFERENCES board (board_id);
ALTER TABLE board_view
    ADD CONSTRAINT FKacr7uth0oixjdh1k6avhscoyp FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- message_foreign_key: 쪽지 연결
-- ---
ALTER TABLE message
    ADD CONSTRAINT FK6xky3htk2s2t2o8xfq1hc6o9a FOREIGN KEY (receiver_id) REFERENCES user (id);
ALTER TABLE message
    ADD CONSTRAINT FKpnecpqicsirhqwixgbj4rbjck FOREIGN KEY (sender_id) REFERENCES user (id);

-- ---
-- message_read_foreign_key: 쪽지 읽음 기록 연결
-- ---
ALTER TABLE message_read
    ADD CONSTRAINT FKeol4i2w4le95c4ia36quo1djv FOREIGN KEY (user_id) REFERENCES user (id);
ALTER TABLE message_read
    ADD CONSTRAINT FKf080n9efdf78r4ojj60twjlob FOREIGN KEY (message_id) REFERENCES message (message_id);

-- 근태와 일정
-- ---
-- attendance_foreign_key: 근태 연결
-- ---
ALTER TABLE attendance
    ADD CONSTRAINT FKf6wfdcw5r8e516kool3ga66s2 FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- leave_foreign_key: 휴가 연결
-- ---
ALTER TABLE `leave`
    ADD CONSTRAINT FKl98y9s9e445y1f0l0l4lo36fa FOREIGN KEY (user_id) REFERENCES user (id);

-- ---
-- recess_foreign_key: 휴진 연결
-- ---
ALTER TABLE recess
    ADD CONSTRAINT FK8fyelyx2ysgmh8iswq18p3xu3 FOREIGN KEY (user_id) REFERENCES user (id);

-- 교육과 설문
-- ---
-- education_record_foreign_key: 교육 이수 기록 연결
-- ---
ALTER TABLE education_record
    ADD CONSTRAINT fk_education_record_course FOREIGN KEY (course_id) REFERENCES education_course (course_id);

-- 즐겨찾기
-- ---
-- work_site_role_foreign_key: 업무 사이트를 볼 권한 연결
-- ---
ALTER TABLE work_site_role
    ADD CONSTRAINT fk_work_site_role_site FOREIGN KEY (site_id) REFERENCES work_site (site_id);

-- 인공지능 운영
