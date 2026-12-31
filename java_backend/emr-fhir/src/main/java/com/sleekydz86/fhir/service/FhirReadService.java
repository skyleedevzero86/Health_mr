package com.sleekydz86.fhir.service;

import org.springframework.data.domain.Pageable;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionItemRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.fhir.exception.FhirResourceNotFoundException;
import com.sleekydz86.fhir.exception.InvalidFhirSearchException;
import com.sleekydz86.fhir.mapper.*;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import org.hl7.fhir.r4.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.function.Function;

@Service
@Transactional
public class FhirReadService {
    private final PatientRepository patients;
    private final UserRepository users;
    private final TreatmentRepository treatments;
    private final ExaminationResultRepository observations;
    private final DiagnosisCertificateRepository conditions;
    private final PrescriptionItemRepository medicationRequests;
    private final PatientFhirMapper patientMapper;
    private final PractitionerFhirMapper practitionerMapper;
    private final EncounterFhirMapper encounterMapper;
    private final ObservationFhirMapper observationMapper;
    private final ConditionFhirMapper conditionMapper;
    private final MedicationRequestFhirMapper medicationMapper;
    private final FhirContactMasking masking;
    private final AuditService auditService;

    public FhirReadService(PatientRepository patients, UserRepository users, TreatmentRepository treatments,
                           ExaminationResultRepository observations, DiagnosisCertificateRepository conditions,
                           PrescriptionItemRepository medicationRequests, PatientFhirMapper patientMapper,
                           PractitionerFhirMapper practitionerMapper, EncounterFhirMapper encounterMapper,
                           ObservationFhirMapper observationMapper, ConditionFhirMapper conditionMapper,
                           MedicationRequestFhirMapper medicationMapper, FhirContactMasking masking,
                           AuditService auditService) {
        this.patients = patients;
        this.users = users;
        this.treatments = treatments;
        this.observations = observations;
        this.conditions = conditions;
        this.medicationRequests = medicationRequests;
        this.patientMapper = patientMapper;
        this.practitionerMapper = practitionerMapper;
        this.encounterMapper = encounterMapper;
        this.observationMapper = observationMapper;
        this.conditionMapper = conditionMapper;
        this.medicationMapper = medicationMapper;
        this.masking = masking;
        this.auditService = auditService;
    }

    public Patient patient(Long userId, Long id, String reason) {
        Patient resource = patients.findByPatientNoAndInttCd(id, institution())
                .map(source -> patientMapper.toFhir(source, masking.patientDetail(source)))
                .orElseThrow(() -> new FhirResourceNotFoundException("Patient", id));
        auditService.logRead(userId, "Patient", String.valueOf(id), reason);
        return resource;
    }

    public Practitioner practitioner(Long userId, Long id, String reason) {
        Practitioner resource = users.findMemberById(id, institution())
                .map(source -> practitionerMapper.toFhir(source, masking.staff(source)))
                .orElseThrow(() -> new FhirResourceNotFoundException("Practitioner", id));
        auditService.logRead(userId, "User", String.valueOf(id), reason);
        return resource;
    }

    public Encounter encounter(Long userId, Long id, String reason) {
        Encounter resource = encounterMapper.toFhir(treatments.findById(id).filter(item -> institution().equals(item.getInttCd())).orElseThrow(() -> new FhirResourceNotFoundException("Encounter", id)));
        auditService.logRead(userId, "Treatment", String.valueOf(id), reason);
        return resource;
    }

    public Observation observation(Long userId, Long id, String reason) {
        Observation resource = observationMapper.toFhir(observations.findById(id).filter(item -> institution().equals(item.getInttCd())).orElseThrow(() -> new FhirResourceNotFoundException("Observation", id)));
        auditService.logRead(userId, "ExaminationResult", String.valueOf(id), reason);
        return resource;
    }

    public Condition condition(Long userId, Long id, String reason) {
        Condition resource = conditionMapper.toFhir(conditions.findByIdAndInttCd(id, institution()).orElseThrow(() -> new FhirResourceNotFoundException("Condition", id)));
        auditService.logRead(userId, "DiagnosisCertificate", String.valueOf(id), reason);
        return resource;
    }

    public MedicationRequest medicationRequest(Long userId, Long id, String reason) {
        MedicationRequest resource = medicationMapper.toFhir(medicationRequests.findByItemIdAndInttCd(id, institution()).orElseThrow(() -> new FhirResourceNotFoundException("MedicationRequest", id)));
        auditService.logRead(userId, "Prescription", "item:" + id, reason);
        return resource;
    }

    public Bundle patients(Long userId, String name, String reason) {
        var sources = name == null || name.isBlank()
                ? patients.findAllByInttCd(institution())
                : patients.findByPatientNameContainingAndInttCd(name, institution());
        auditService.logRead(userId, "Patient", searchTarget(name), reason);
        return bundle("Patient", sources, source -> patientMapper.toFhir(source, masking.patientSearch(source)));
    }

    public Bundle practitioners(Long userId, String name, String reason) {
        var sources = users.findMembersByRoleIn(List.of(RoleType.DOCTOR, RoleType.NURSE), institution()).stream()
                .filter(user -> name == null || name.isBlank()
                        || user.getName().toLowerCase(java.util.Locale.ROOT)
                        .contains(name.toLowerCase(java.util.Locale.ROOT)))
                .toList();
        auditService.logRead(userId, "User", searchTarget(name), reason);
        return bundle("Practitioner", sources, source -> practitionerMapper.toFhir(source, masking.staff(source)));
    }

    public Bundle encounters(Long userId, String subject, String reason) {
        Long patientNo = patientNo(subject);
        auditService.logRead(userId, "Treatment", "patient:" + patientNo, reason);
        return bundle("Encounter", treatments.findByPatientNoAndInttCd(patientNo, institution(), Pageable.unpaged()).getContent(), encounterMapper::toFhir);
    }

    public Bundle observations(Long userId, String subject, String code, String reason) {
        Long patientNo = patientNo(subject);
        auditService.logRead(userId, "ExaminationResult", "patient:" + patientNo, reason);
        List<Observation> resources = observations.findByPatientEntity_PatientNoAndInttCd(patientNo, institution()).stream()
                .map(observationMapper::toFhir)
                .filter(item -> matchesCode(item.getCode(), code))
                .toList();
        return bundleResources("Observation", resources);
    }

    public Bundle conditions(Long userId, String subject, String reason) {
        Long patientNo = patientNo(subject);
        auditService.logRead(userId, "DiagnosisCertificate", "patient:" + patientNo, reason);
        return bundle("Condition", conditions.findListByPatientNoAndInttCd(patientNo, institution()), conditionMapper::toFhir);
    }

    public Bundle medicationRequests(Long userId, String subject, String reason) {
        Long patientNo = patientNo(subject);
        auditService.logRead(userId, "Prescription", "patient:" + patientNo, reason);
        return bundle("MedicationRequest", medicationRequests.findByPatientNoAndInttCd(patientNo, institution()), medicationMapper::toFhir);
    }

    private static String searchTarget(String name) {
        return name == null || name.isBlank() ? "all" : "search:name";
    }

    private static String institution() {
        return TenantContext.requireTenantId();
    }

    private Long patientNo(String subject) {
        if (subject == null || !subject.matches("Patient/\\d{1,18}")) {
            throw new InvalidFhirSearchException("subject must use the form Patient/{id}");
        }
        return Long.valueOf(subject.substring("Patient/".length()));
    }

    private boolean matchesCode(CodeableConcept concept, String requested) {
        if (requested == null || requested.isBlank()) return true;
        String code = requested.contains("|") ? requested.substring(requested.lastIndexOf('|') + 1) : requested;
        return concept.getCoding().stream().anyMatch(coding -> code.equals(coding.getCode()));
    }

    private <T, R extends Resource> Bundle bundle(String type, List<T> sources, Function<T, R> mapper) {
        return bundleResources(type, sources.stream().map(mapper).toList());
    }

    private Bundle bundleResources(String type, List<? extends Resource> resources) {
        Bundle bundle = new Bundle().setType(Bundle.BundleType.SEARCHSET).setTotal(resources.size());
        resources.forEach(resource -> bundle.addEntry().setFullUrl(type + "/" + resource.getIdElement().getIdPart()).setResource(resource));
        return bundle;
    }
}
