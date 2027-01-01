package com.sleekydz86.app.flow;

import com.sleekydz86.care.signature.dto.MySignatureResponse;
import com.sleekydz86.care.signature.dto.SignatureRegisterRequest;
import com.sleekydz86.care.signature.entity.SignatureEndReason;
import com.sleekydz86.care.signature.entity.SignatureMethod;
import com.sleekydz86.care.signature.service.StaffSignatureService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class StaffSignatureMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String PASSWORD = "Sign!2345";

    @Autowired
    private StaffSignatureService signatureService;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private StringRedisTemplate loginAttempts;

    private final Map<String, byte[]> stored = new HashMap<>();

    @BeforeEach
    void prepare() {
        jdbc.update("DELETE FROM staff_signature");
        jdbc.update("UPDATE `user` SET password = ?, role = 'DOCTOR', account_status = 'ACTIVE'", passwordEncoder.encode(PASSWORD));
        stored.clear();
        doAnswer(call -> stored.put(call.getArgument(0), call.getArgument(1)))
                .when(documentObjectStorage).put(anyString(), any(), eq("image/png"));
        when(documentObjectStorage.get(anyString())).thenAnswer(call -> stored.get(call.<String>getArgument(0)));
    }

    @Test
    @DisplayName("서명을 바꾸면 새 판이 생기고 예전 판과 파일은 그대로 남는다")
    void changeKeepsOldVersion() {
        // given
        signatureService.register(doctor(), request(20));
        byte[] first = signatureService.image(doctor());

        // when
        MySignatureResponse changed = signatureService.register(doctor(), request(60));

        // then
        assertThat(changed.registered()).isTrue();
        assertThat(changed.versions()).extracting(MySignatureResponse.Version::versionNo).containsExactly(2, 1);
        assertThat(changed.versions()).extracting(MySignatureResponse.Version::active).containsExactly(true, false);
        assertThat(changed.versions().get(1).endReason()).isEqualTo(SignatureEndReason.CHANGED);
        assertThat(stored).hasSize(2).allSatisfy((key, content) ->
                assertThat(key).startsWith("signatures/" + HOME + "/" + doctor() + "/"));
        assertThat(signatureService.image(doctor())).isNotEqualTo(first);
    }

    @Test
    @DisplayName("사용을 멈추면 그림을 볼 수 없고 이력은 남으며 다시 등록하면 다음 판이 된다")
    void stopKeepsHistory() {
        // given
        signatureService.register(doctor(), request(20));

        // when
        MySignatureResponse stopped = signatureService.stop(doctor(), PASSWORD);

        // then
        assertThat(stopped.registered()).isFalse();
        assertThat(stopped.versions().get(0).endReason()).isEqualTo(SignatureEndReason.STOPPED);
        assertThatThrownBy(() -> signatureService.image(doctor())).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> signatureService.stop(doctor(), PASSWORD)).isInstanceOf(NotFoundException.class);
        assertThat(signatureService.register(doctor(), request(20)).versions().get(0).versionNo()).isEqualTo(2);
    }

    @Test
    @DisplayName("비밀번호가 틀리면 파일도 기록도 만들지 않는다")
    @SuppressWarnings("unchecked")
    void wrongPasswordStoresNothing() {
        // given
        SignatureRegisterRequest wrong = new SignatureRegisterRequest(SignatureMethod.DRAW, png(20), "Wrong!2345");

        // when then
        assertThatThrownBy(() -> signatureService.register(doctor(), wrong)).isInstanceOf(BusinessException.class);
        String loginId = "doctor-" + HOME;
        verify(loginAttempts).execute(any(RedisScript.class),
                eq(List.of("failed_attempt:" + loginId, "locked_account:" + loginId, "running_attempt:" + loginId)),
                eq("5"), eq(String.valueOf(TimeUnit.HOURS.toMillis(1))), eq("1800000"));
        verify(documentObjectStorage, never()).put(anyString(), any(), anyString());
        assertThat(count()).isZero();
    }

    @Test
    @DisplayName("관리자와 다른 병원 의사와 역할이 바뀐 사람은 서명을 다룰 수 없다")
    void othersAreRefused() {
        // given
        Long home = doctor();
        signatureService.register(home, request(20));

        // when then
        enter(OTHER);
        assertThatThrownBy(() -> signatureService.register(home, request(20))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> signatureService.image(home)).isInstanceOf(NotFoundException.class);
        assertThat(signatureService.get(home).versions()).isEmpty();

        enter(HOME);
        TenantContext.setAdmin(true);
        assertThatThrownBy(() -> signatureService.register(home, request(20))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> signatureService.get(home)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> signatureService.image(home)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> signatureService.stop(home, PASSWORD)).isInstanceOf(ForbiddenException.class);

        enter(HOME);
        jdbc.update("UPDATE `user` SET role = 'NURSE' WHERE id = ?", home);
        assertThatThrownBy(() -> signatureService.register(home, request(20))).isInstanceOf(ForbiddenException.class);
        assertThat(count()).isEqualTo(1);
        assertThat(stored).as("거절한 요청은 파일을 남기지 않는다").hasSize(1);
    }

    @Test
    @DisplayName("저장소의 그림이 바뀌었으면 보여 주지 않는다")
    void changedFileIsRefused() {
        // given
        signatureService.register(doctor(), request(20));
        stored.replaceAll((key, content) -> new byte[]{1, 2, 3});

        // when then
        assertThatThrownBy(() -> signatureService.image(doctor())).isInstanceOf(BusinessException.class)
                .hasMessageContaining("등록한 것과 다릅니다");
    }

    @Test
    @DisplayName("같은 의사가 동시에 두 번 등록해도 차례로 처리되어 쓰는 서명은 하나다")
    void concurrentRegistrationLeavesOneActive() throws Exception {
        // given
        Long doctor = doctor();

        // when
        Throwable second = whileOpen(() -> signatureService.register(doctor, request(20)),
                () -> signatureService.register(doctor, request(60)));

        // then
        assertThat(second).isNull();
        assertThat(count()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM staff_signature WHERE active_owner IS NOT NULL", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT version_no FROM staff_signature WHERE active_owner IS NOT NULL", Integer.class)).isEqualTo(2);
    }

    @Test
    @DisplayName("서명을 바꾸는 도중에 온 사용 중지는 기다렸다가 새 서명을 멈춘다")
    void stopAfterChangeStopsNewVersion() throws Exception {
        // given
        Long doctor = doctor();
        signatureService.register(doctor, request(20));

        // when
        Throwable stopped = whileOpen(() -> signatureService.register(doctor, request(60)),
                () -> signatureService.stop(doctor, PASSWORD));

        // then
        assertThat(stopped).isNull();
        assertThat(jdbc.queryForList("SELECT CONCAT(version_no, end_reason) FROM staff_signature ORDER BY version_no", String.class))
                .containsExactly("1CHANGED", "2STOPPED");
        assertThat(signatureService.get(doctor).registered()).isFalse();
    }

    @Test
    @DisplayName("데이터베이스가 한 의사에게 쓰는 서명을 두 개 허용하지 않는다")
    void databaseRefusesTwoActive() {
        // given
        signatureService.register(doctor(), request(20));

        // when then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO staff_signature (intt_cd, user_id, version_no, method, object_key, sha256, "
                + "size_bytes, active_owner, created_at) SELECT intt_cd, user_id, 9, method, 'other', sha256, size_bytes, active_owner, "
                + "created_at FROM staff_signature")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("감사 기록에는 판과 방법만 남고 그림과 비밀번호와 파일 위치는 남지 않는다")
    void auditHasNoSecrets() {
        // given
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'STAFF_SIGNATURE'", Integer.class);

        // when
        signatureService.register(doctor(), request(20));
        signatureService.image(doctor());
        signatureService.stop(doctor(), PASSWORD);

        // then
        List<String> rows = jdbc.queryForList("SELECT CONCAT_WS('|', action_type, before_data, after_data) FROM audit_log "
                + "WHERE entity_type = 'STAFF_SIGNATURE' ORDER BY id", String.class);
        assertThat(rows).hasSize(before + 3);
        assertThat(rows.subList(before, rows.size())).satisfiesExactly(
                row -> assertThat(row).startsWith("SIGNATURE_REGISTER").contains("version=1"),
                row -> assertThat(row).startsWith("READ"),
                row -> assertThat(row).startsWith("SIGNATURE_STOP"));
        assertThat(rows).allSatisfy(row -> assertThat(row).doesNotContain(PASSWORD, "signatures/", "iVBOR"));
    }

    @Test
    @DisplayName("기존 데이터베이스용 SQL 을 두 번 실행해도 새 데이터베이스와 구조가 같고 자료가 남는다")
    void upgradeSectionMatchesNewDatabase() throws Exception {
        // given
        List<String> expected = shape();
        Path section = MigrationSql.upgrade("create_staff_signature_table");
        jdbc.execute("DROP TABLE signed_document_file, signed_document, staff_signature");

        // when
        run(section);
        signatureService.register(doctor(), request(20));
        run(section);

        // then
        assertThat(shape()).isEqualTo(expected);
        assertThat(count()).isEqualTo(1);
    }

    private static void run(Path section) throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(section), StandardCharsets.UTF_8));
        }
    }

    private List<String> shape() {
        return jdbc.queryForList("SELECT CONCAT_WS('|', 'column', column_name, column_type, is_nullable, column_default, collation_name, column_comment) AS line "
                + "FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'staff_signature' "
                + "UNION ALL SELECT CONCAT_WS('|', 'index', index_name, non_unique, seq_in_index, column_name) "
                + "FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'staff_signature' "
                + "UNION ALL SELECT CONCAT_WS('|', 'foreign', constraint_name, referenced_table_name, update_rule, delete_rule) "
                + "FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE() AND table_name = 'staff_signature' "
                + "ORDER BY line", String.class);
    }

    private int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM staff_signature", Integer.class);
    }

    private static SignatureRegisterRequest request(int top) {
        return new SignatureRegisterRequest(SignatureMethod.DRAW, png(top), PASSWORD);
    }

    private static String png(int top) {
        BufferedImage image = new BufferedImage(300, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D pen = image.createGraphics();
        pen.setColor(Color.BLACK);
        pen.fillRect(30, top, 200, 6);
        pen.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
