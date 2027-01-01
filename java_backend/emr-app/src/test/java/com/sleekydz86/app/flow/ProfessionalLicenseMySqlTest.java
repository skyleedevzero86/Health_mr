package com.sleekydz86.app.flow;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.domain.user.dto.LicenseLinkResponse;
import com.sleekydz86.domain.user.dto.LicenseRequest;
import com.sleekydz86.domain.user.dto.UserRehireRequest;
import com.sleekydz86.domain.user.service.AccountSuspensionService;
import com.sleekydz86.domain.user.service.ProfessionalLicenseQuery;
import com.sleekydz86.domain.user.service.ProfessionalLicenseService;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.LicenseKind;
import com.sleekydz86.domain.user.type.LicenseStatus;
import com.sleekydz86.domain.user.type.ProfessionalLinkStatus;
import com.sleekydz86.domain.user.type.SuspensionReason;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class ProfessionalLicenseMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String PASSWORD = "Sign!2345";
    private static final List<String> TABLES = List.of("medical_professional", "medical_license", "professional_account");

    @Autowired
    private ProfessionalLicenseService licenseService;
    @Autowired
    private ProfessionalLicenseQuery licenseQuery;
    @Autowired
    private AccountSuspensionService suspensionService;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private UserService userService;
    @Autowired
    private StringRedisTemplate loginAttempts;

    private Long admin;
    private Long doctor;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void prepare() {
        when(loginAttempts.opsForValue()).thenReturn(mock(ValueOperations.class));
        admin = member("chief-kang", "ADMIN");
        doctor = member("doctor-yoon", "DOCTOR");
        asAdmin(HOME);
    }

    @AfterEach
    void keepTables() throws Exception {
        if (tables() < TABLES.size()) {
            jdbc.update("UPDATE `user` SET license_number = NULL");
            upgrade();
        }
    }

    @Test
    @DisplayName("면허는 본인이 확인하고 시스템 관리자가 승인한 뒤에만 서명에 쓸 수 있다")
    void needsConfirmAndApproval() {
        // given
        licenseService.request(admin, doctor, license("12345"));
        Long linkId = linkId(doctor);

        // when then
        assertThat(licenseQuery.usable(doctor).number()).isNull();
        assertThatThrownBy(() -> licenseService.approve(admin, linkId)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("본인이 아직");
        enter(HOME);
        assertThatThrownBy(() -> licenseService.confirm(doctor, linkId, "Wrong!2345")).isInstanceOf(BusinessException.class);
        licenseService.confirm(doctor, linkId, PASSWORD);
        assertThat(licenseQuery.usable(doctor).number()).isNull();
        assertThatThrownBy(() -> licenseService.approve(admin, linkId)).isInstanceOf(ForbiddenException.class);
        asAdmin(HOME);
        licenseService.approve(admin, linkId);
        assertThat(licenseQuery.usable(doctor).number()).isEqualTo("12345");
        assertThatThrownBy(() -> licenseService.approve(admin, linkId)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("새 아이디로 재입사하면 승인 뒤 같은 의료인으로 이어지고 예전 계정과 서명은 그대로 끝난 채 남는다")
    void newAccountJoinsSameProfessional() {
        // given
        approved(doctor, "12345");
        signature(doctor, HOME);
        suspensionService.retire(admin, doctor);
        Long again = member("doctor-yoon-new", "DOCTOR");

        // when
        licenseService.request(admin, again, license("12345"));
        LicenseLinkResponse waiting = licenseService.list(ProfessionalLinkStatus.REQUESTED, PageRequest.of(0, 20)).getContent().get(0);
        Throwable early = catchThrowable(() -> licenseService.approve(admin, linkId(again)));
        confirmAndApprove(again);

        // then
        assertThat(waiting.otherAccounts()).isEqualTo(1);
        assertThat(waiting.sameNameAndBirth()).isTrue();
        assertThat(early).isInstanceOf(BusinessException.class);
        assertThat(licenseQuery.usable(again).number()).isEqualTo("12345");
        assertThat(count("medical_professional")).isEqualTo(1);
        assertThat(count("medical_license")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, doctor)).isEqualTo("RETIRED");
        assertThat(activeSignatures(doctor)).isEmpty();
        assertThat(activeSignatures(again)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_permission_grant WHERE user_id = ?", Integer.class, again)).isZero();
    }

    @Test
    @DisplayName("다른 사람이 같은 면허번호를 넣어도 저절로 이어지지 않고 이름과 생년월일이 다르다고 알려 주며 거절할 수 있다")
    void sameNumberIsNotSamePerson() {
        // given
        approved(doctor, "12345");
        Long stranger = member("doctor-min", "DOCTOR");
        jdbc.update("UPDATE `user` SET name = '민서준' WHERE id = ?", stranger);
        licenseService.request(admin, stranger, license("12345"));

        // when
        LicenseLinkResponse waiting = licenseService.list(ProfessionalLinkStatus.REQUESTED, PageRequest.of(0, 20)).getContent().get(0);
        licenseService.close(admin, waiting.linkId(), "면허증의 이름이 다름");

        // then
        assertThat(waiting.sameNameAndBirth()).isFalse();
        assertThat(licenseQuery.usable(stranger).number()).isNull();
        assertThat(licenseQuery.usable(doctor).number()).isEqualTo("12345");
        assertThat(count("medical_license")).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 병원 요청은 볼 수도 처리할 수도 없고 요청한 직원에게는 다른 계정이 있다는 것도 알리지 않는다")
    void otherHospitalStaysHidden() {
        // given
        approved(doctor, "12345");
        asAdmin(OTHER);
        Long other = doctor();
        licenseService.request(admin, other, license("12345"));
        Long linkId = linkId(other);

        // when
        LicenseLinkResponse row = licenseService.of(admin, other).orElseThrow();

        // then
        assertThat(row.otherAccounts()).isNull();
        assertThat(row.sameNameAndBirth()).isNull();
        asAdmin(HOME);
        assertThat(licenseService.list(ProfessionalLinkStatus.REQUESTED, PageRequest.of(0, 20))).isEmpty();
        assertThatThrownBy(() -> licenseService.approve(admin, linkId)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> licenseService.close(admin, linkId, "잘못 등록")).isInstanceOf(NotFoundException.class);
        enter(HOME);
        assertThatThrownBy(() -> licenseService.list(ProfessionalLinkStatus.REQUESTED, PageRequest.of(0, 20)))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("두 병원에 소속된 의사의 요청은 두 병원에서 처리할 수 있고 소속이 없는 병원에서는 보이지 않는다")
    void bothHospitalsHandleSharedDoctor() {
        // given
        licenseService.request(admin, doctor, license("12345"));
        Long linkId = linkId(doctor);
        enter(HOME);
        licenseService.confirm(doctor, linkId, PASSWORD);
        asAdmin(OTHER);
        List<LicenseLinkResponse> beforeJoin = licenseService.list(ProfessionalLinkStatus.REQUESTED, PageRequest.of(0, 20)).getContent();
        Throwable refused = catchThrowable(() -> licenseService.approve(admin, linkId));

        // when
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, false FROM institution WHERE institution_code = ?", doctor, OTHER);
        asAdmin(OTHER);
        List<LicenseLinkResponse> afterJoin = licenseService.list(ProfessionalLinkStatus.REQUESTED, PageRequest.of(0, 20)).getContent();
        licenseService.approve(admin, linkId);

        // then
        assertThat(beforeJoin).isEmpty();
        assertThat(refused).isInstanceOf(NotFoundException.class);
        assertThat(afterJoin).extracting(LicenseLinkResponse::linkId).containsExactly(linkId);
        assertThat(licenseQuery.usable(doctor).number()).isEqualTo("12345");
    }

    @Test
    @DisplayName("직원 관리 권한을 받은 원무에게는 처리 시각과 사유와 면허 상태를 보이지 않고 시스템 관리자에게는 사유를 보인다")
    void staffSeesNoDecision() {
        // given
        Long manager = member("staff-license", "STAFF");
        jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                + "VALUES (?, ?, 'STAFF_MANAGE', 1, ?, NOW(6), '업무 분담')", HOME, manager, admin);
        licenseService.request(admin, doctor, license("12345"));
        licenseService.close(admin, linkId(doctor), "면허증 확인 필요");

        // when
        LicenseLinkResponse forAdmin = licenseService.of(admin, doctor).orElseThrow();
        enter(HOME);
        LicenseLinkResponse forStaff = licenseService.of(manager, doctor).orElseThrow();

        // then
        assertThat(forAdmin.decideReason()).isEqualTo("면허증 확인 필요");
        assertThat(forStaff.linkStatus()).isEqualTo(ProfessionalLinkStatus.REJECTED);
        assertThat(forStaff.decideReason()).isNull();
        assertThat(forStaff.decidedAt()).isNull();
        assertThat(forStaff.requestedAt()).isNull();
        assertThat(forStaff.licenseStatus()).isNull();
    }

    @RepeatedTest(5)
    @DisplayName("같은 면허를 두 의사에게 동시에 등록하면 면허는 하나만 생기고 진 쪽은 다시 시도하라는 안내를 받는다")
    void sameLicenseTogether() throws Exception {
        // given
        Long second = member("doctor-second", "DOCTOR");

        // when
        Throwable refused = whileOpen(() -> {
            asAdmin(HOME);
            licenseService.request(admin, doctor, license("77777"));
        }, () -> {
            asAdmin(HOME);
            licenseService.request(admin, second, license("77777"));
        });

        // then
        assertThat(refused).isInstanceOf(DuplicateException.class);
        assertThat(count("medical_license")).isEqualTo(1);
        assertThat(count("medical_professional")).isEqualTo(1);
        assertThat(count("professional_account")).isEqualTo(1);
    }

    @RepeatedTest(5)
    @DisplayName("한 요청을 승인하는 중에 거절하거나 다시 승인하면 먼저 끝난 결과를 따른다")
    void decisionsTogether() throws Exception {
        // given
        licenseService.request(admin, doctor, license("12345"));
        Long linkId = linkId(doctor);
        enter(HOME);
        licenseService.confirm(doctor, linkId, PASSWORD);

        // when
        Throwable second = whileOpen(() -> {
            asAdmin(HOME);
            licenseService.close(admin, linkId, "면허증 확인 필요");
        }, () -> {
            asAdmin(HOME);
            licenseService.approve(admin, linkId);
        });

        // then
        assertThat(second).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT link_status FROM professional_account", String.class)).isEqualTo("REJECTED");
        assertThat(licenseQuery.usable(doctor).number()).isNull();
    }

    @Test
    @DisplayName("퇴사해도 면허는 유효한 채로 남고 같은 계정으로 돌아오면 다시 쓰지만 서명은 새로 등록해야 한다")
    void leavingKeepsLicenseAndEndsSignature() {
        // given
        approved(doctor, "12345");
        signature(doctor, HOME);
        jdbc.update("UPDATE `user` SET employee_no = 'D-1' WHERE id = ?", doctor);

        // when
        suspensionService.suspend(admin, doctor, SuspensionReason.TRANSFER, null);
        List<Long> afterLeaving = activeSignatures(doctor);
        suspensionService.restore(admin, doctor, "D-2");

        // then
        assertThat(afterLeaving).isEmpty();
        assertThat(activeSignatures(doctor)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT license_status FROM medical_license", String.class)).isEqualTo("VALID");
        assertThat(licenseQuery.usable(doctor).number()).isEqualTo("12345");
    }

    @Test
    @DisplayName("본인이 탈퇴하거나 퇴직한 뒤 재입사해도 예전 서명은 살아나지 않는다")
    void withdrawalAndRehireEndSignature() {
        // given
        Long second = member("doctor-seo", "DOCTOR");
        signature(doctor, HOME);
        signature(second, HOME);
        jdbc.update("UPDATE `user` SET account_status = 'RETIRED', employee_no = 'D-7' WHERE id = ?", second);
        UserRehireRequest rehire = new UserRehireRequest();
        ReflectionTestUtils.setField(rehire, "employeeNo", "D-8");
        ReflectionTestUtils.setField(rehire, "inttCd", HOME);
        ReflectionTestUtils.setField(rehire, "departmentId",
                jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'INTERNAL'", Long.class));
        ReflectionTestUtils.setField(rehire, "hireDate", LocalDate.of(2027, 1, 4));

        // when
        userService.requestRehire(admin, second, rehire);
        enter(HOME);
        suspensionService.withdraw(doctor, PASSWORD);

        // then
        assertThat(activeSignatures(second)).isEmpty();
        assertThat(activeSignatures(doctor)).isEmpty();
    }

    @Test
    @DisplayName("휴직은 근무가 이어지므로 서명을 끝내지 않는다")
    void leaveKeepsSignature() {
        // given
        signature(doctor, HOME);

        // when
        suspensionService.suspend(admin, doctor, SuspensionReason.LEAVE, null);

        // then
        assertThat(activeSignatures(doctor)).hasSize(1);
    }

    @Test
    @DisplayName("두 병원에서 일하는 의사를 한 병원에서 퇴직 처리하면 그 병원 소속과 서명만 끝난다")
    void retiringInOneHospitalKeepsOther() {
        // given
        approved(doctor, "12345");
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, false FROM institution WHERE institution_code = ?", doctor, OTHER);
        signature(doctor, HOME);
        signature(doctor, OTHER);

        // when
        suspensionService.retire(admin, doctor);

        // then
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, doctor)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForList("SELECT i.institution_code FROM user_institution ui JOIN institution i "
                + "ON i.institution_id = ui.institution_id WHERE ui.user_id = ?", String.class, doctor)).containsExactly(OTHER);
        assertThat(jdbc.queryForList("SELECT intt_cd FROM staff_signature WHERE user_id = ? AND active_owner IS NOT NULL",
                String.class, doctor)).containsExactly(OTHER);
        assertThat(licenseQuery.usable(doctor).number()).isEqualTo("12345");
    }

    @Test
    @DisplayName("한 병원에서 휴직 중인 겸직 의사를 퇴직 처리하면 그 병원 권한과 서명만 끝나고 정지 기록이 퇴직으로 바뀐다")
    void retiringSuspendedDoctorEndsOnlyThatHospital() {
        // given
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, false FROM institution WHERE institution_code = ?", doctor, OTHER);
        for (String institution : List.of(HOME, OTHER)) {
            signature(doctor, institution);
            jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                    + "VALUES (?, ?, 'PAYMENT_VIEW', 1, ?, NOW(6), '업무 분담')", institution, doctor, admin);
        }
        suspensionService.suspend(admin, doctor, SuspensionReason.LEAVE, null);

        // when
        suspensionService.retire(admin, doctor);

        // then
        assertThat(jdbc.queryForObject("SELECT reason FROM account_suspension WHERE user_id = ?", String.class, doctor)).isEqualTo("TRANSFER");
        assertThat(jdbc.queryForList("SELECT intt_cd FROM staff_signature WHERE user_id = ? AND active_owner IS NOT NULL",
                String.class, doctor)).containsExactly(OTHER);
        assertThat(jdbc.queryForList("SELECT intt_cd FROM finance_permission_grant WHERE user_id = ? AND active_marker = 1",
                String.class, doctor)).containsExactly(OTHER);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, doctor)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("다른 병원에서 휴직 중인 겸직 의사를 퇴직 처리하면 계정은 퇴직되지 않고 휴직한 병원으로 복귀할 수 있다")
    void retiringDoctorOnLeaveElsewhereKeepsThatLeave() {
        // given
        worksInBoth();
        asAdmin(OTHER);
        suspensionService.suspend(admin, doctor, SuspensionReason.LEAVE, null);
        asAdmin(HOME);

        // when
        suspensionService.retire(admin, doctor);

        // then
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, doctor)).isEqualTo("SUSPENDED");
        assertThat(jdbc.queryForList("SELECT CONCAT(intt_cd, ' ', reason) FROM account_suspension WHERE user_id = ? AND active_owner IS NOT NULL ORDER BY intt_cd",
                String.class, doctor)).containsExactly(HOME + " TRANSFER", OTHER + " LEAVE");
        assertThat(activeInstitutions("staff_signature", "active_owner IS NOT NULL")).containsExactly(OTHER);
        assertThat(activeInstitutions("finance_permission_grant", "active_marker = 1")).containsExactly(OTHER);
        asAdmin(OTHER);
        suspensionService.restore(admin, doctor, null);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, doctor)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForList("SELECT i.institution_code FROM user_institution m JOIN institution i ON i.institution_id = m.institution_id WHERE m.user_id = ?",
                String.class, doctor)).containsExactly(OTHER);
    }

    @Test
    @DisplayName("주 소속이 아닌 병원에서 휴직 중이어도 그 병원에서 퇴직 처리할 수 있고 휴직할 때 적은 메모는 남는다")
    void retiringSuspendedDoctorAtSecondHospital() {
        // given
        worksInBoth();
        asAdmin(OTHER);
        suspensionService.suspend(admin, doctor, SuspensionReason.LEAVE, "봄까지 휴직");

        // when
        suspensionService.retire(admin, doctor);

        // then
        assertThat(jdbc.queryForObject("SELECT CONCAT(intt_cd, ' ', reason, ' ', note) FROM account_suspension WHERE user_id = ?", String.class, doctor))
                .isEqualTo(OTHER + " TRANSFER 봄까지 휴직");
        assertThat(activeInstitutions("staff_signature", "active_owner IS NOT NULL")).containsExactly(HOME);
        assertThat(activeInstitutions("finance_permission_grant", "active_marker = 1")).containsExactly(HOME);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, doctor)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("한 병원에서 휴직하고 다른 병원에서 퇴직한 의사를 휴직한 병원에서도 퇴직 처리하면 계정은 퇴직되고 두 병원의 정지는 남는다")
    void retiringFromBothHospitalsRetiresAccount() {
        // given
        worksInBoth();
        asAdmin(OTHER);
        suspensionService.suspend(admin, doctor, SuspensionReason.LEAVE, null);
        asAdmin(HOME);
        suspensionService.retire(admin, doctor);
        asAdmin(OTHER);

        // when
        suspensionService.retire(admin, doctor);

        // then
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, doctor)).isEqualTo("RETIRED");
        assertThat(jdbc.queryForList("SELECT intt_cd FROM account_suspension WHERE user_id = ? AND active_owner IS NOT NULL", String.class, doctor))
                .containsExactlyInAnyOrder(HOME, OTHER);
        assertThat(activeInstitutions("staff_signature", "active_owner IS NOT NULL")).isEmpty();
        assertThat(activeInstitutions("finance_permission_grant", "active_marker = 1")).isEmpty();
    }

    private void worksInBoth() {
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, false FROM institution WHERE institution_code = ?", doctor, OTHER);
        for (String institution : List.of(HOME, OTHER)) {
            signature(doctor, institution);
            jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                    + "VALUES (?, ?, 'PAYMENT_VIEW', 1, ?, NOW(6), '업무 분담')", institution, doctor, admin);
        }
    }

    private List<String> activeInstitutions(String table, String active) {
        return jdbc.queryForList("SELECT intt_cd FROM " + table + " WHERE user_id = ? AND " + active, String.class, doctor);
    }

    @Test
    @DisplayName("자격정지로 바꾸면 이 면허를 쓰는 모든 계정이 서명할 수 없고 유효로 되돌리면 다시 쓴다")
    void suspendedLicenseStopsEveryAccount() {
        // given
        approved(doctor, "12345");
        Long second = member("doctor-yoon-second", "DOCTOR");
        approved(second, "12345");

        // when
        licenseService.changeStatus(admin, linkId(doctor), LicenseStatus.SUSPENDED);

        // then
        assertThat(licenseQuery.usable(doctor).number()).isNull();
        assertThat(licenseQuery.usable(second).number()).isNull();
        licenseService.changeStatus(admin, linkId(doctor), LicenseStatus.VALID);
        assertThat(licenseQuery.usable(second).number()).isEqualTo("12345");
    }

    @Test
    @DisplayName("의사가 아니거나 자기 것이거나 이미 승인된 면허가 있으면 요청할 수 없고 0 으로 시작하는 번호는 입력에서 걸린다")
    void requestRules() {
        // given
        Long nurse = member("nurse-license", "NURSE");
        approved(doctor, "12345");

        // when then
        assertThatThrownBy(() -> licenseService.request(admin, nurse, license("777"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> licenseService.request(doctor, doctor, license("777"))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> licenseService.request(admin, doctor, license("777"))).isInstanceOf(BusinessException.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(license("012345"))).hasSize(1);
            assertThat(factory.getValidator().validate(license(""))).hasSize(1);
            assertThat(factory.getValidator().validate(license("12345"))).isEmpty();
        }
    }

    @Test
    @DisplayName("감사 기록에 면허번호와 비밀번호가 남지 않는다")
    void auditHasNoNumber() {
        // given
        approved(doctor, "7654321");

        // when
        List<String> audits = jdbc.queryForList("SELECT CONCAT_WS('|', action_type, entity_id, before_data, after_data, reason) "
                + "FROM audit_log WHERE entity_type = 'PROFESSIONAL_LINK' ORDER BY id", String.class);

        // then
        assertThat(audits).hasSize(3).allSatisfy(line -> assertThat(line).doesNotContain("7654321", PASSWORD));
    }

    @Test
    @DisplayName("기존 데이터베이스용 SQL 은 면허번호를 확인 전으로 옮기고 두 번 실행해도 같으며 새 데이터베이스와 구조가 같다")
    void upgradeMovesNumbers() throws Exception {
        // given
        List<String> expected = shape();
        dropTables();
        jdbc.update("UPDATE `user` SET license_number = '12345' WHERE id = ?", doctor);
        jdbc.update("UPDATE `user` SET license_number = ' ' WHERE id = ?", admin);

        // when
        upgrade();
        upgrade();

        // then
        assertThat(shape()).isEqualTo(expected);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', a.user_id, a.intt_cd, a.link_status, l.license_kind, l.license_number, "
                + "l.verified_at IS NULL) FROM professional_account a JOIN medical_license l ON l.professional_id = a.professional_id", String.class))
                .containsExactly(doctor + "|" + HOME + "|REQUESTED|DOCTOR|12345|1");
        assertThat(count("medical_professional")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT license_number FROM `user` WHERE id = ?", String.class, doctor)).isEqualTo("12345");
    }

    @Test
    @DisplayName("옮길 때 같은 면허번호가 둘이면 새 표를 만들기 전에 멈춘다")
    void upgradeStopsOnDuplicate() throws Exception {
        // given
        dropTables();
        jdbc.update("UPDATE `user` SET license_number = '12345' WHERE id IN (?, ?)", doctor, admin);

        // when
        Throwable stopped = catchThrowable(this::upgrade);

        // then
        assertThat(stopped).hasStackTraceContaining("duplicate_license_number_needs_check");
        assertThat(tables()).isZero();
    }

    private int tables() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                + "AND table_name IN ('" + String.join("', '", TABLES) + "')", Integer.class);
    }

    private void dropTables() {
        TABLES.reversed().forEach(table -> jdbc.execute("DROP TABLE " + table));
    }

    private void upgrade() throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            ScriptUtils.executeSqlScript(connection, new EncodedResource(
                    new FileSystemResource(MigrationSql.upgrade("create_medical_professional_tables")), StandardCharsets.UTF_8));
        }
    }

    private List<String> shape() {
        String tables = "('" + String.join("', '", TABLES) + "')";
        return jdbc.queryForList("SELECT CONCAT_WS('|', 'column', table_name, column_name, column_type, is_nullable, column_default, "
                + "collation_name, column_comment) AS line FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name IN " + tables
                + " UNION ALL SELECT CONCAT_WS('|', 'index', table_name, index_name, non_unique, seq_in_index, column_name) "
                + "FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name IN " + tables
                + " UNION ALL SELECT CONCAT_WS('|', 'foreign', table_name, constraint_name, referenced_table_name, update_rule, delete_rule) "
                + "FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE() AND table_name IN " + tables
                + " UNION ALL SELECT CONCAT_WS('|', 'check', c.constraint_name, c.check_clause) FROM information_schema.check_constraints c "
                + "JOIN information_schema.table_constraints t ON t.constraint_schema = c.constraint_schema AND t.constraint_name = c.constraint_name "
                + "WHERE c.constraint_schema = DATABASE() AND t.table_name IN " + tables + " ORDER BY line", String.class);
    }

    private void approved(Long userId, String number) {
        licenseService.request(admin, userId, license(number));
        confirmAndApprove(userId);
    }

    private void confirmAndApprove(Long userId) {
        Long linkId = linkId(userId);
        enter(HOME);
        licenseService.confirm(userId, linkId, PASSWORD);
        asAdmin(HOME);
        licenseService.approve(admin, linkId);
    }

    private static LicenseRequest license(String number) {
        return new LicenseRequest(LicenseKind.DOCTOR, number, null);
    }

    private Long linkId(Long userId) {
        return jdbc.queryForObject("SELECT link_id FROM professional_account WHERE active_user = ?", Long.class, userId);
    }

    private void signature(Long userId, String institution) {
        jdbc.update("INSERT INTO staff_signature (intt_cd, user_id, version_no, method, object_key, sha256, size_bytes, active_owner, created_at) "
                + "VALUES (?, ?, 1, 'DRAW', ?, REPEAT('a', 64), 10, ?, NOW(6))", institution, userId,
                "signatures/" + institution + "/" + userId, institution + ":" + userId);
    }

    private List<Long> activeSignatures(Long userId) {
        return jdbc.queryForList("SELECT signature_id FROM staff_signature WHERE user_id = ? AND active_owner IS NOT NULL", Long.class, userId);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static void asAdmin(String institution) {
        enter(institution);
        TenantContext.setAdmin(true);
    }

    private Long member(String loginId, String role) {
        jdbc.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, birth, department_id) "
                + "SELECT ?, '윤서하', ?, ?, 'ACTIVE', ?, '1980-05-05', id FROM department WHERE department_code = 'INTERNAL'",
                loginId, passwordEncoder.encode(PASSWORD), role, HOME);
        Long id = jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, true FROM institution WHERE institution_code = ?", id, HOME);
        return id;
    }
}
