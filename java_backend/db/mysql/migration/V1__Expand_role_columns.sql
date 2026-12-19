-- 약사와 의무기록실 역할이 추가되어 role 열을 넓힌다.
-- ddl-auto=update는 기존 열의 길이나 ENUM 값 목록을 바꾸지 않는다. 이미 만들어진 DB에는 직접 실행한다.
-- Hibernate가 role 열을 MySQL ENUM으로 만들었어도 VARCHAR로 바꾸면 새 값을 넣을 수 있다.

ALTER TABLE `user` MODIFY COLUMN `role` VARCHAR(20) NOT NULL;
ALTER TABLE `employment_history` MODIFY COLUMN `role` VARCHAR(20) NOT NULL;
