package com.sleekydz86.support.survey;

import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.support.EmrSupportApplicationTests;
import com.sleekydz86.support.survey.dto.SurveyDtos.AnswerItem;
import com.sleekydz86.support.survey.dto.SurveyDtos.AnswerRequest;
import com.sleekydz86.support.survey.dto.SurveyDtos.AssignRequest;
import com.sleekydz86.support.survey.dto.SurveyDtos.QuestionRequest;
import com.sleekydz86.support.survey.dto.SurveyDtos.QuestionsRequest;
import com.sleekydz86.support.survey.dto.SurveyDtos.SaveRequest;
import com.sleekydz86.support.survey.dto.SurveyDtos.TargetsRequest;
import com.sleekydz86.support.survey.service.SurveyService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = EmrSupportApplicationTests.TestApp.class)
@org.springframework.context.annotation.Import(SurveyMySqlTest.SurveyManagers.class)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
class SurveyMySqlTest {

    private static long sequence = 800000L;
    private static boolean migrated;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        DirectMySqlTestSupport.register(registry);
        registry.add("spring.jpa.properties.hibernate.globally_quoted_identifiers", () -> "false");
    }

    @Autowired
    private SurveyService surveyService;

    @Autowired
    private SurveyManagers managers;

    static class SurveyManagers implements com.sleekydz86.domain.permission.OperationPermissionPolicy {

        private final java.util.Set<String> granted = java.util.concurrent.ConcurrentHashMap.newKeySet();

        void grant(String institution, Long userId) {
            granted.add(institution + ":" + userId);
        }

        @Override
        public boolean isAllowed(Long userId, com.sleekydz86.domain.permission.OperationPermission permission) {
            return permission == com.sleekydz86.domain.permission.OperationPermission.SURVEY_MANAGE
                    && granted.contains(TenantContext.requireTenantId() + ":" + userId);
        }

        @Override
        public void require(Long userId, com.sleekydz86.domain.permission.OperationPermission permission) {
            if (!isAllowed(userId, permission)) {
                throw new ForbiddenException("권한이 없습니다.");
            }
        }

        @Override
        public boolean managesPeople(Long userId) {
            return false;
        }

        @Override
        public List<Long> holders(String institution, com.sleekydz86.domain.permission.OperationPermission permission) {
            return List.of();
        }

        @Override
        public void revokeAll(Long actorId, Long userId, String reason) {
        }

        @Override
        public void revokeIn(Long actorId, Long userId, String institution, String reason) {
        }
    }

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private UserInstitutionRepository userInstitutionRepository;

    @Autowired
    private com.sleekydz86.domain.user.repository.UserRepository userRepository;

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void schemaFromMigrationScripts() throws Exception {
        if (migrated) {
            return;
        }
        try (Connection connection = dataSource.getConnection()) {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
            var jdbc = new JdbcTemplate(dataSource);
            for (String table : List.of("survey_answer", "survey_target", "survey_choice", "survey_question",
                    "survey")) {
                jdbc.execute("DROP TABLE IF EXISTS " + table);
            }
            for (String file : List.of("create_survey_table", "create_survey_question_table",
                    "create_survey_choice_table", "create_survey_target_table",
                    "create_survey_answer_table")) {
                ScriptUtils.executeSqlScript(connection, new FileSystemResource(MigrationSql.upgrade(file)));
            }
        }
        migrated = true;
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private static void enter(String institution) {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(institution));
        TenantContext.setTenantId(institution);
    }

    private Long userIn(String institution) {
        long id = sequence++;
        var user = userRepository.saveAndFlush(com.sleekydz86.domain.user.entity.UserEntity.builder()
                .role(com.sleekydz86.domain.user.type.RoleType.STAFF)
                .accountStatus(com.sleekydz86.domain.user.type.AccountStatus.ACTIVE)
                .loginId(com.sleekydz86.domain.common.valueobject.LoginId.of("surv" + id))
                .password(com.sleekydz86.domain.common.valueobject.Password.fromEncrypted("encoded-password"))
                .name("담당직원")
                .gender(com.sleekydz86.domain.user.type.Gender.MALE)
                .email(com.sleekydz86.domain.common.valueobject.Email.of("surv" + id + "@example.com"))
                .telNum(com.sleekydz86.domain.common.valueobject.PhoneNumber.of("010-5555-" + String.format("%04d", id % 10000)))
                .build());
        InstitutionEntity found = institutionRepository.findByInstitutionCode(institution)
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode(institution).institutionName("기관" + institution).build()));
        userInstitutionRepository.saveAndFlush(UserInstitution.builder().user(user).institution(found).isPrimary(true).build());
        return user.getId();
    }

    private Long managerIn(String institution) {
        Long manager = userIn(institution);
        managers.grant(institution, manager);
        return manager;
    }

    private Long openStaffSurvey(Long manager, List<Long> targets) {
        Long surveyId = surveyService.create(manager, new SaveRequest("STAFF", "근무 환경", null,
                LocalDate.now(), LocalDate.now().plusDays(1))).surveyId();
        surveyService.replaceQuestions(manager, surveyId, new QuestionsRequest(List.of(
                new QuestionRequest("SCALE5", "만족도", true, null),
                new QuestionRequest("SHORT", "의견", false, null))));
        surveyService.addTargets(manager, surveyId, new TargetsRequest(targets));
        surveyService.open(manager, surveyId);
        return surveyId;
    }

    private AnswerRequest answerOf(Long userId, Long targetId) {
        var questions = surveyService.answerForm(userId, targetId).questions();
        return new AnswerRequest(List.of(new AnswerItem(questions.get(0).questionId(), null, 4, null),
                new AnswerItem(questions.get(1).questionId(), null, null, "휴게실이 필요합니다")));
    }

    @Test
    @DisplayName("직원이어도 관리 권한이 없으면 거부하고 다른 기관 설문은 보이지 않는다")
    void managementNeedsGrantAndIsIsolated() {
        // given
        enter("S001");
        Long manager = managerIn("S001");
        Long staff = userIn("S001");
        Long surveyId = openStaffSurvey(manager, List.of(staff));

        // when then
        assertThatThrownBy(() -> surveyService.list(staff, null, null, 0, 20)).isInstanceOf(ForbiddenException.class);
        enter("S002");
        Long foreign = managerIn("S002");
        assertThatThrownBy(() -> surveyService.get(foreign, surveyId)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> surveyService.list(manager, null, null, 0, 20)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("같은 대상에 동시에 응답해도 한 번만 저장되고 서술 응답은 암호화된다")
    void concurrentAnswerIsStoredOnceAndEncrypted() throws Exception {
        // given
        enter("S003");
        Long manager = managerIn("S003");
        Long staff = userIn("S003");
        Long surveyId = openStaffSurvey(manager, List.of(staff));
        var mine = surveyService.myTargets(staff, 0, 20);
        Long targetId = mine.getContent().get(0).targetId();
        AnswerRequest request = answerOf(staff, targetId);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);

        // when
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> {
                enter("S003");
                try {
                    start.await();
                    surveyService.answer(staff, targetId, request);
                    return true;
                } catch (RuntimeException rejected) {
                    return false;
                } finally {
                    TenantContext.clear();
                }
            }));
        }
        start.countDown();
        int succeeded = 0;
        for (var result : results) {
            if (result.get(60, TimeUnit.SECONDS)) {
                succeeded++;
            }
        }
        pool.shutdown();

        // then
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(mine.getTotalElements()).isEqualTo(1);
        assertThat(succeeded).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM survey_answer WHERE survey_id = ?", Long.class, surveyId))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT text_value FROM survey_answer WHERE survey_id = ? AND text_value IS NOT NULL",
                String.class, surveyId)).doesNotContain("휴게실");
    }

    @Test
    @DisplayName("응답을 끝낸 대상은 배정해도 미응답으로 돌아가지 않는다")
    void assignmentDoesNotReopenFinishedTarget() {
        // given
        enter("S005");
        Long manager = managerIn("S005");
        Long staff = userIn("S005");
        var jdbc = new JdbcTemplate(dataSource);
        Long surveyId = surveyService.create(manager, new SaveRequest("PATIENT", "외래 만족도", null,
                LocalDate.now(), LocalDate.now().plusDays(1))).surveyId();
        jdbc.update("INSERT INTO survey_target (survey_id, intt_cd, target_ref, status, answered_at, created_at) "
                + "VALUES (?, 'S005', 1, 'ANSWERED', NOW(6), NOW(6))", surveyId);
        Long targetId = jdbc.queryForObject("SELECT target_id FROM survey_target WHERE survey_id = ?", Long.class, surveyId);

        // when
        var result = surveyService.assign(manager, surveyId, new AssignRequest(List.of(targetId), staff));

        // then
        assertThat(result.assigned()).isZero();
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM survey_target WHERE target_id = ?", String.class, targetId))
                .isEqualTo("ANSWERED");
    }

    @Test
    @DisplayName("열 명이 응답하고 종료하면 분포와 평균을 돌려준다")
    void resultsAfterTenAnswers() {
        // given
        enter("S004");
        Long manager = managerIn("S004");
        List<Long> staff = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            staff.add(userIn("S004"));
        }
        Long surveyId = openStaffSurvey(manager, staff);
        for (Long user : staff) {
            Long targetId = surveyService.myTargets(user, 0, 20).getContent().get(0).targetId();
            surveyService.answer(user, targetId, answerOf(user, targetId));
        }

        // when
        surveyService.close(manager, surveyId);
        var result = surveyService.results(manager, surveyId);
        var list = surveyService.list(manager, "STAFF", "CLOSED", 0, 20);
        var targets = surveyService.targets(manager, surveyId, null, 0, 5);

        // then
        assertThat(result.masked()).isFalse();
        assertThat(result.questions().get(0).average()).isEqualTo(4.0);
        assertThat(list.getContent().get(0).answeredCount()).isEqualTo(10L);
        assertThat(targets.getTotalElements()).isEqualTo(10L);
        assertThat(targets.getContent()).allSatisfy(target -> assertThat(target.answeredAt()).isNull());
    }
}
