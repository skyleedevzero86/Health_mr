package com.sleekydz86.finance.qualification.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.finance.qualification.dto.AllQualificationsResponse;
import com.sleekydz86.finance.qualification.dto.BasicLivelihoodResponse;
import com.sleekydz86.finance.qualification.dto.HealthInsuranceResponse;
import com.sleekydz86.finance.qualification.dto.MedicalAssistanceResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.Map;
import java.util.Set;

@Service
@Slf4j
public class QualificationService {

    private final WebClient.Builder webClientBuilder;
    private final PatientService patientService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final AuditService auditService;
    private static final String CACHE_PREFIX_QUALIFICATION = "qualification:confirmed:";
    private static final long CACHE_TTL_DAYS = 1;
    private static final Duration LOOKUP_TIMEOUT = Duration.ofSeconds(10);
    private static final Set<String> HEALTH_INSURANCE_TYPES = Set.of("일반", "의원", "약국");
    private static final Set<String> MEDICAL_ASSISTANCE_TYPES = Set.of("1종", "2종");
    private WebClient webClient;

    public QualificationService(
            WebClient.Builder webClientBuilder,
            PatientService patientService,
            RedisTemplate<String, Object> redisTemplate,
            AuditService auditService,
            @Value("${qualification.mock-api-url}") String mockApiUrl) {
        this.webClientBuilder = webClientBuilder;
        this.patientService = patientService;
        this.redisTemplate = redisTemplate;
        this.auditService = auditService;
        this.webClient = webClientBuilder.baseUrl(mockApiUrl).build();
    }

    public Mono<AllQualificationsResponse> readAllQualifications(Long userId, Long patientNo, String reason) {
        return getAllQualifications(patientNo)
                .publishOn(Schedulers.boundedElastic())
                .doOnNext(response -> auditService.logRead(userId, "Qualification", "patient:" + patientNo, reason));
    }

    public Mono<HealthInsuranceResponse> readHealthInsurance(Long userId, Long patientNo, String reason) {
        patientService.getPatientInInstitution(patientNo);
        return getHealthInsuranceInfo(patientNo)
                .publishOn(Schedulers.boundedElastic())
                .doOnNext(response -> auditService.logRead(userId, "Qualification", "patient:" + patientNo + ":health-insurance", reason));
    }

    public Mono<MedicalAssistanceResponse> readMedicalAssistance(Long userId, Long patientNo, String reason) {
        patientService.getPatientInInstitution(patientNo);
        return getMedicalAssistanceInfo(patientNo)
                .publishOn(Schedulers.boundedElastic())
                .doOnNext(response -> auditService.logRead(userId, "Qualification", "patient:" + patientNo + ":medical-assistance", reason));
    }

    public Mono<BasicLivelihoodResponse> readBasicLivelihood(Long userId, Long patientNo, String reason) {
        patientService.getPatientInInstitution(patientNo);
        return getBasicLivelihoodInfo(patientNo)
                .publishOn(Schedulers.boundedElastic())
                .doOnNext(response -> auditService.logRead(userId, "Qualification", "patient:" + patientNo + ":basic-livelihood", reason));
    }

    public Mono<HealthInsuranceResponse> getHealthInsuranceInfo(Long patientNo) {
        String patientRrn = patientService.findPatientRrnByPatientNo(patientNo);
        return getHealthInsuranceInfoByRrn(patientRrn);
    }

    public Mono<HealthInsuranceResponse> getHealthInsuranceInfoByRrn(String patientRrn) {
        return webClient.post()
                .uri("/health")
                .bodyValue(Map.of("patientRrn", patientRrn))
                .retrieve()
                .onStatus(status -> status.is4xxClientError(), response -> {
                    if (response.statusCode().equals(HttpStatus.NOT_FOUND)) {
                        return Mono.error(new NotFoundException("건강보험 자격 정보를 찾을 수 없습니다."));
                    }
                    return response.createException().flatMap(Mono::error);
                })
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {
                })
                .switchIfEmpty(emptyAnswer())
                .map(this::mapToHealthInsuranceResponse);
    }

    public Mono<MedicalAssistanceResponse> getMedicalAssistanceInfo(Long patientNo) {
        String patientRrn = patientService.findPatientRrnByPatientNo(patientNo);
        return getMedicalAssistanceInfoByRrn(patientRrn);
    }

    public Mono<MedicalAssistanceResponse> getMedicalAssistanceInfoByRrn(String patientRrn) {
        return webClient.post()
                .uri("/medical-assistance")
                .bodyValue(Map.of("patientRrn", patientRrn))
                .retrieve()
                .onStatus(status -> status.is4xxClientError(), response -> {
                    if (response.statusCode().equals(HttpStatus.NOT_FOUND)) {
                        return Mono.error(new NotFoundException("의료급여 자격 정보를 찾을 수 없습니다."));
                    }
                    return response.createException().flatMap(Mono::error);
                })
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {
                })
                .switchIfEmpty(emptyAnswer())
                .map(this::mapToMedicalAssistanceResponse);
    }

    public Mono<BasicLivelihoodResponse> getBasicLivelihoodInfo(Long patientNo) {
        String patientRrn = patientService.findPatientRrnByPatientNo(patientNo);
        return getBasicLivelihoodInfoByRrn(patientRrn);
    }

    public Mono<BasicLivelihoodResponse> getBasicLivelihoodInfoByRrn(String patientRrn) {
        return webClient.post()
                .uri("/basic-livelihood")
                .bodyValue(Map.of("patientRrn", patientRrn))
                .retrieve()
                .onStatus(status -> status.is4xxClientError(), response -> {
                    if (response.statusCode().equals(HttpStatus.NOT_FOUND)) {
                        return Mono.error(new NotFoundException("기초생활수급자 자격 정보를 찾을 수 없습니다."));
                    }
                    return response.createException().flatMap(Mono::error);
                })
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {
                })
                .switchIfEmpty(emptyAnswer())
                .map(this::mapToBasicLivelihoodResponse);
    }

    public Mono<AllQualificationsResponse> getAllQualifications(Long patientNo) {
        patientService.getPatientInInstitution(patientNo);
        String cacheKey = CACHE_PREFIX_QUALIFICATION + TenantContext.requireTenantId() + ":" + patientNo;

        AllQualificationsResponse cached = (AllQualificationsResponse) redisTemplate.opsForValue().get(cacheKey);
        if (cached != null) {
            log.debug("자격 정보 캐시 히트: PatientNo={}", patientNo);
            return Mono.just(cached);
        }

        return getVerifiedQualifications(patientNo)
                .doOnNext(response -> {
                    if (!hasKnownTypes(response)) {
                        log.warn("자격은 있지만 종류를 알 수 없어 저장하지 않습니다");
                        return;
                    }
                    redisTemplate.opsForValue().set(cacheKey, response, CACHE_TTL_DAYS, TimeUnit.DAYS);
                    log.debug("자격 정보 캐시 저장: PatientNo={}", patientNo);
                });
    }

    public Mono<AllQualificationsResponse> getVerifiedQualifications(Long patientNo) {
        return Mono.zip(
                        getHealthInsuranceInfo(patientNo).onErrorReturn(NotFoundException.class,
                                new HealthInsuranceResponse(false, null, null, null)),
                        getMedicalAssistanceInfo(patientNo).onErrorReturn(NotFoundException.class,
                                new MedicalAssistanceResponse(false, null, null)),
                        getBasicLivelihoodInfo(patientNo).onErrorReturn(NotFoundException.class,
                                new BasicLivelihoodResponse(false, null, null)))
                .map(tuple -> {
                    AllQualificationsResponse response = new AllQualificationsResponse();
                    response.setPatientNo(patientNo);
                    response.setHealthInsurance(tuple.getT1());
                    response.setMedicalAssistance(tuple.getT2());
                    response.setBasicLivelihood(tuple.getT3());
                    return response;
                })
                .timeout(LOOKUP_TIMEOUT);
    }

    private static boolean hasKnownTypes(AllQualificationsResponse response) {
        HealthInsuranceResponse health = response.getHealthInsurance();
        MedicalAssistanceResponse assistance = response.getMedicalAssistance();
        return (!health.getEligible() || HEALTH_INSURANCE_TYPES.contains(String.valueOf(health.getType())))
                && (!assistance.getEligible() || MEDICAL_ASSISTANCE_TYPES.contains(String.valueOf(assistance.getType())));
    }

    private static <T> Mono<T> emptyAnswer() {
        return Mono.error(() -> new BusinessException("자격 조회 응답에 내용이 없습니다."));
    }

    private static boolean eligibleOf(Map<String, Object> answer) {
        if (answer.get("eligible") instanceof Boolean eligible) {
            return eligible;
        }
        throw new BusinessException("자격 조회 응답에 자격 여부가 없습니다.");
    }

    private HealthInsuranceResponse mapToHealthInsuranceResponse(Map<String, Object> map) {
        HealthInsuranceResponse response = new HealthInsuranceResponse();
        response.setEligible(eligibleOf(map));
        response.setType((String) map.get("type"));
        response.setInsuranceNumber((String) map.get("insuranceNumber"));
        response.setInsuranceCompany((String) map.get("insuranceCompany"));
        return response;
    }

    private MedicalAssistanceResponse mapToMedicalAssistanceResponse(Map<String, Object> map) {
        MedicalAssistanceResponse response = new MedicalAssistanceResponse();
        response.setEligible(eligibleOf(map));
        response.setType((String) map.get("type"));
        response.setAssistanceNumber((String) map.get("assistanceNumber"));
        return response;
    }

    private BasicLivelihoodResponse mapToBasicLivelihoodResponse(Map<String, Object> map) {
        BasicLivelihoodResponse response = new BasicLivelihoodResponse();
        response.setEligible(eligibleOf(map));
        response.setType((String) map.get("type"));
        response.setRecipientNumber((String) map.get("recipientNumber"));
        return response;
    }
}