package com.sleekydz86.care.consent.fhir;

import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;
import org.hl7.fhir.r4.model.Attachment;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Consent;
import org.hl7.fhir.r4.model.DocumentReference;
import org.hl7.fhir.r4.model.Enumerations;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

@Component
public class ConsentFhirMapper {
    public static final String CONSENT_SYSTEM = "urn:kr-emr:consent";
    public static final String TEMPLATE_SYSTEM = "urn:kr-emr:consent-template";
    public static final String DOCUMENT_SYSTEM = "urn:kr-emr:document";
    public static final String VERSION_SYSTEM = "urn:kr-emr:document-version";
    public static final String SHA256_EXTENSION = "urn:kr-emr:document-sha256";

    public Consent toConsent(ConfirmedConsent source) {
        ConsentInstanceEntity consent = source.consent();
        Consent target = new Consent();
        target.setId(String.valueOf(consent.getConsentId()));
        target.addIdentifier().setSystem(CONSENT_SYSTEM).setValue(String.valueOf(consent.getConsentId()));
        target.setStatus(superseded(consent) ? Consent.ConsentState.INACTIVE : Consent.ConsentState.ACTIVE);
        target.setScope(new CodeableConcept(new Coding("http://terminology.hl7.org/CodeSystem/consentscope", "treatment", "Treatment")));
        target.addCategory(patientConsent());
        target.setPatient(new Reference("Patient/" + consent.getPatientNo()));
        if (consent.getSignedAt() != null) target.setDateTime(date(consent.getSignedAt()));
        target.addPerformer(signer(consent));
        target.setSource(new Reference("DocumentReference/" + consent.getConsentId()));
        target.setPolicyRule(new CodeableConcept(new Coding().setSystem(TEMPLATE_SYSTEM)
                .setVersion(String.valueOf(consent.getTemplateVersion())).setCode(consent.getTemplateCode())));
        return target;
    }

    public DocumentReference toDocument(ConfirmedConsent source) {
        ConsentInstanceEntity consent = source.consent();
        DocumentReference target = new DocumentReference();
        target.setId(String.valueOf(consent.getConsentId()));
        target.setMasterIdentifier(new Identifier().setSystem(VERSION_SYSTEM)
                .setValue(consent.getDocumentId() + "." + consent.getDocumentVersion()));
        target.addIdentifier().setSystem(DOCUMENT_SYSTEM).setValue(String.valueOf(consent.getDocumentId()));
        target.setStatus(superseded(consent) ? Enumerations.DocumentReferenceStatus.SUPERSEDED
                : Enumerations.DocumentReferenceStatus.CURRENT);
        target.setDocStatus(DocumentReference.ReferredDocumentStatus.FINAL);
        target.setType(patientConsent());
        target.setSubject(new Reference("Patient/" + consent.getPatientNo()));
        target.setDate(date(consent.getConfirmedAt() == null ? source.storedAt() : consent.getConfirmedAt()));
        if (consent.getConfirmedBy() != null) {
            target.setAuthenticator(new Reference("Practitioner/" + consent.getConfirmedBy()));
        }
        if (consent.getCorrectsConsentId() != null) {
            target.addRelatesTo().setCode(DocumentReference.DocumentRelationshipType.REPLACES)
                    .setTarget(new Reference("DocumentReference/" + consent.getCorrectsConsentId()));
        }
        if (consent.getTreatmentId() != null) {
            target.getContext().addEncounter(new Reference("Encounter/" + consent.getTreatmentId()));
        }
        Attachment file = new Attachment().setContentType(source.contentType()).setSize(Math.toIntExact(source.sizeBytes()))
                .setCreation(date(source.storedAt()));
        file.addExtension(SHA256_EXTENSION, new StringType(source.sha256()));
        target.addContent().setAttachment(file);
        return target;
    }

    private static boolean superseded(ConsentInstanceEntity consent) {
        return switch (consent.getStatus()) {
            case CONFIRMED -> false;
            case SUPERSEDED -> true;
            case ISSUED, SIGNED, CANCELLED ->
                    throw new IllegalArgumentException("확정하지 않은 동의서는 FHIR 로 내보내지 않습니다.");
        };
    }

    private static Reference signer(ConsentInstanceEntity consent) {
        if ("PROXY".equals(consent.getSignerType())) {
            return new Reference().setType("RelatedPerson").setDisplay(consent.getSignerRelation());
        }
        return new Reference("Patient/" + consent.getPatientNo());
    }

    private static CodeableConcept patientConsent() {
        return new CodeableConcept(new Coding("http://loinc.org", "59284-0", "Patient Consent"));
    }

    private static Date date(LocalDateTime value) {
        return Date.from(value.atZone(ZoneId.systemDefault()).toInstant());
    }
}
