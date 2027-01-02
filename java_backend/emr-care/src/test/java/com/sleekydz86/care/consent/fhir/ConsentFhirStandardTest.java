package com.sleekydz86.care.consent.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.validation.FhirValidator;
import ca.uhn.fhir.validation.ResultSeverityEnum;
import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;
import com.sleekydz86.care.consent.entity.ConsentStatus;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import org.hl7.fhir.common.hapi.validation.support.CommonCodeSystemsTerminologyService;
import org.hl7.fhir.common.hapi.validation.support.InMemoryTerminologyServerValidationSupport;
import org.hl7.fhir.common.hapi.validation.support.ValidationSupportChain;
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator;
import org.hl7.fhir.r4.model.Consent;
import org.hl7.fhir.r4.model.DocumentReference;
import org.hl7.fhir.r4.model.Enumerations;
import org.hl7.fhir.r4.model.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConsentFhirStandardTest {

    private static final FhirContext CONTEXT = FhirContext.forR4Cached();
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 1, 9, 30);
    private static final String HASH = "ab".repeat(32);
    private static FhirValidator validator;

    private final ConsentFhirMapper mapper = new ConsentFhirMapper();

    @BeforeAll
    static void prepareValidator() {
        ValidationSupportChain support = new ValidationSupportChain(CONTEXT.getValidationSupport(),
                new InMemoryTerminologyServerValidationSupport(CONTEXT), new CommonCodeSystemsTerminologyService(CONTEXT));
        validator = CONTEXT.newValidator().registerValidatorModule(new FhirInstanceValidator(support));
    }

    @AfterEach
    void leave() {
        SecurityContextHolder.clearContext();
    }

    private static List<String> problems(Resource resource) {
        return validator.validateWithResult(CONTEXT.newJsonParser().encodeResourceToString(resource)).getMessages().stream()
                .filter(message -> message.getSeverity().ordinal() >= ResultSeverityEnum.ERROR.ordinal())
                .map(message -> resource.fhirType() + " " + message.getLocationString() + " " + message.getMessage())
                .toList();
    }

    private static ConfirmedConsent consent(long id, int version, ConsentStatus status, Long corrects, String signer, Long treatment) {
        ConsentInstanceEntity source = mock(ConsentInstanceEntity.class);
        when(source.getConsentId()).thenReturn(id);
        when(source.getStatus()).thenReturn(status);
        when(source.getTemplateCode()).thenReturn("SURGERY");
        when(source.getTemplateVersion()).thenReturn(3);
        when(source.getPatientNo()).thenReturn(123L);
        when(source.getTreatmentId()).thenReturn(treatment);
        when(source.getSignerType()).thenReturn(signer);
        when(source.getSignerName()).thenReturn("남도현");
        when(source.getSignerRelation()).thenReturn("PROXY".equals(signer) ? "배우자" : null);
        when(source.getSignedAt()).thenReturn(AT);
        when(source.getConfirmedBy()).thenReturn(7L);
        when(source.getConfirmedAt()).thenReturn(AT.plusMinutes(5));
        when(source.getDocumentId()).thenReturn(40L);
        when(source.getDocumentVersion()).thenReturn(version);
        when(source.getCorrectsConsentId()).thenReturn(corrects);
        return new ConfirmedConsent(source, HASH, "application/pdf", 20_480L, AT.plusMinutes(6));
    }

    @Test
    @DisplayName("검증기는 범위가 없는 동의와 상태가 없는 문서를 실제로 잡아낸다")
    void validatorFindsBrokenConsent() {
        // given
        Consent consent = mapper.toConsent(consent(11L, 1, ConsentStatus.CONFIRMED, null, "SELF", 45L));
        consent.setScope(null);
        DocumentReference document = mapper.toDocument(consent(11L, 1, ConsentStatus.CONFIRMED, null, "SELF", 45L));
        document.setStatus(null);

        // when
        List<String> withoutScope = problems(consent);
        List<String> withoutStatus = problems(document);

        // then
        assertThat(withoutScope).anyMatch(problem -> problem.contains("scope"));
        assertThat(withoutStatus).anyMatch(problem -> problem.contains("status"));
    }

    @Test
    @DisplayName("확정본과 대체된 옛 동의서와 대리 서명과 진료 없는 동의서가 모두 FHIR R4 표준 검증을 통과한다")
    void confirmedConsentsFollowStandard() {
        // given
        List<ConfirmedConsent> sources = List.of(
                consent(11L, 1, ConsentStatus.SUPERSEDED, null, "SELF", 45L),
                consent(12L, 2, ConsentStatus.CONFIRMED, 11L, "PROXY", 45L),
                consent(13L, 1, ConsentStatus.CONFIRMED, null, "SELF", null));

        // when
        List<String> problems = sources.stream().flatMap(source -> Stream.of(mapper.toConsent(source), mapper.toDocument(source)))
                .flatMap(resource -> problems(resource).stream()).distinct().toList();

        // then
        assertThat(problems).isEmpty();
    }

    @Test
    @DisplayName("대체된 동의서는 끝난 것으로 정정본은 어느 문서를 대신하는지와 몇 번째 버전인지가 함께 나간다")
    void versionsStayConnected() {
        // given
        ConfirmedConsent original = consent(11L, 1, ConsentStatus.SUPERSEDED, null, "SELF", 45L);
        ConfirmedConsent correction = consent(12L, 2, ConsentStatus.CONFIRMED, 11L, "SELF", 45L);

        // when
        DocumentReference before = mapper.toDocument(original);
        DocumentReference after = mapper.toDocument(correction);

        // then
        assertThat(mapper.toConsent(original).getStatus()).isEqualTo(Consent.ConsentState.INACTIVE);
        assertThat(mapper.toConsent(correction).getStatus()).isEqualTo(Consent.ConsentState.ACTIVE);
        assertThat(before.getStatus()).isEqualTo(Enumerations.DocumentReferenceStatus.SUPERSEDED);
        assertThat(after.getStatus()).isEqualTo(Enumerations.DocumentReferenceStatus.CURRENT);
        assertThat(before.getRelatesTo()).isEmpty();
        assertThat(after.getRelatesToFirstRep().getCode()).isEqualTo(DocumentReference.DocumentRelationshipType.REPLACES);
        assertThat(after.getRelatesToFirstRep().getTarget().getReference()).isEqualTo("DocumentReference/11");
        assertThat(List.of(before.getMasterIdentifier().getValue(), after.getMasterIdentifier().getValue())).containsExactly("40.1", "40.2");
        assertThat(after.getContentFirstRep().getAttachment().getExtensionString(ConsentFhirMapper.SHA256_EXTENSION)).isEqualTo(HASH);
    }

    @Test
    @DisplayName("대리인이 서명하면 환자가 아니라 관계만 적고 대리인 이름은 내보내지 않는다")
    void proxyNameStaysInside() {
        // given
        ConfirmedConsent source = consent(12L, 1, ConsentStatus.CONFIRMED, null, "PROXY", 45L);

        // when
        Consent consent = mapper.toConsent(source);
        String sent = CONTEXT.newJsonParser().encodeResourceToString(consent);

        // then
        assertThat(consent.getPerformerFirstRep().getDisplay()).isEqualTo("배우자");
        assertThat(consent.getPerformerFirstRep().getReference()).isNull();
        assertThat(sent).doesNotContain("남도현");
    }

    @ParameterizedTest
    @EnumSource(value = ConsentStatus.class, names = {"ISSUED", "SIGNED", "CANCELLED"})
    @DisplayName("확정하지 않은 동의서는 잘못 넘어와도 자원으로 만들지 않는다")
    void unconfirmedIsNeverMapped(ConsentStatus status) {
        // given
        ConfirmedConsent source = consent(14L, 1, status, null, "SELF", 45L);

        // when then
        assertThatThrownBy(() -> mapper.toConsent(source)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("확정하지 않은 동의서는 FHIR 로 내보내지 않습니다.");
        assertThatThrownBy(() -> mapper.toDocument(source)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("확정하지 않은 동의서는 FHIR 로 내보내지 않습니다.");
    }

    @ParameterizedTest(name = "{0} 허용={1}")
    @CsvSource({"DOCTOR,true", "NURSE,true", "MEDICAL_RECORDS,true", "ADMIN,true", "STAFF,false", "PHARMACIST,false", "GUEST,false"})
    @DisplayName("동의서 FHIR 조회는 일반 동의서 조회와 같은 역할만 된다")
    void rolesMatchOrdinaryRead(String role, boolean allowed) throws Exception {
        // given
        ConsentFhirController controller = new ConsentFhirController(mock(ConsentFhirService.class), CONTEXT);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(5L, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));

        for (String name : List.of("consent", "consents", "document", "documents")) {
            // when
            Method method = Arrays.stream(ConsentFhirController.class.getDeclaredMethods())
                    .filter(item -> item.getName().equals(name)).findFirst().orElseThrow();
            MockHttpServletResponse response = new MockHttpServletResponse();
            boolean passed = new AuthInterceptor().preHandle(new MockHttpServletRequest("GET", "/fhir"), response,
                    new HandlerMethod(controller, method));

            // then
            assertThat(passed).as(name).isEqualTo(allowed);
            assertThat(response.getStatus()).isEqualTo(allowed ? 200 : 403);
            assertThat(response.getErrorMessage()).isEqualTo(allowed ? null : "권한이 없습니다.");
        }
    }
}
