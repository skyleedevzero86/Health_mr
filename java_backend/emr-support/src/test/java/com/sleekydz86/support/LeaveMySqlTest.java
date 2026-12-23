package com.sleekydz86.support;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.attendance.entity.LeaveEntity;
import com.sleekydz86.support.attendance.repository.LeaveRepository;
import com.sleekydz86.support.attendance.type.LeaveType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrSupportApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledOnMySqlTarget
class LeaveMySqlTest {

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.properties.hibernate.globally_quoted_identifiers", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @Autowired
    private LeaveRepository leaveRepository;
    @Autowired
    private UserRepository userRepository;

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("이름을 따옴표로 감싸지 않는 설정에서도 휴진을 저장하고 직원별로 찾는다")
    void leaveIsStoredAndFoundWithoutGlobalQuoting() {
        // given
        UserEntity user = userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.DOCTOR)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("leave7401"))
                .password(Password.fromEncrypted("encoded-password"))
                .name("담당의사")
                .gender(Gender.FEMALE)
                .build());
        LocalDate day = LocalDate.of(2027, 1, 4);

        // when
        leaveRepository.saveAndFlush(LeaveEntity.builder().userEntity(user).leaveType(LeaveType.values()[0])
                .startDate(day).endDate(day.plusDays(1)).build());

        // then
        assertThat(leaveRepository.findByUserEntity_Id(user.getId())).singleElement()
                .satisfies(found -> assertThat(found.getStartDate()).isEqualTo(day));
    }
}
