package com.sleekydz86.fhir.patientchange;

import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import com.sleekydz86.core.security.encryption.UnreadableValue;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity(name = "Hl7PatientChange")
@Table(name = "hl7_patient_change")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Hl7PatientChangeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "change_id")
    private Long changeId;

    @Column(name = "message_id", nullable = false, unique = true, updatable = false)
    private Long messageId;

    @Column(name = "intt_cd", nullable = false, length = 10, updatable = false)
    private String inttCd;

    @Column(name = "patient_no", updatable = false)
    private Long patientNo;

    @Column(name = "sent_at", updatable = false)
    private LocalDateTime sentAt;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "received_name", length = 1000, updatable = false)
    private String receivedName;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "received_birth", length = 500, updatable = false)
    private String receivedBirth;

    @Column(name = "received_gender", length = 1, updatable = false)
    private String receivedGender;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12, columnDefinition = "VARCHAR(12)")
    private PatientChangeStatus status;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "previous_name", length = 1000)
    private String previousName;

    @Column(name = "reject_reason", length = 200)
    private String rejectReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    static Hl7PatientChangeEntity of(Long messageId, String inttCd, ReceivedPatient received) {
        Hl7PatientChangeEntity entity = new Hl7PatientChangeEntity();
        entity.messageId = messageId;
        entity.inttCd = inttCd;
        entity.patientNo = received.patientNo();
        entity.sentAt = received.sentAt();
        entity.receivedName = received.name();
        entity.receivedBirth = received.birth() == null ? null : received.birth().toString();
        entity.receivedGender = received.gender();
        entity.status = PatientChangeStatus.PENDING;
        entity.createdAt = LocalDateTime.now();
        return entity;
    }

    LocalDate birth() {
        String readable = UnreadableValue.orNull(receivedBirth);
        return readable == null ? null : LocalDate.parse(readable);
    }

    void markUnchanged() {
        this.status = PatientChangeStatus.UNCHANGED;
    }

    void apply(Long userId, String previousName) {
        this.status = PatientChangeStatus.APPLIED;
        this.previousName = previousName;
        decide(userId);
    }

    void reject(Long userId, String reason) {
        this.status = PatientChangeStatus.REJECTED;
        this.rejectReason = reason;
        decide(userId);
    }

    private void decide(Long userId) {
        this.decidedBy = userId;
        this.decidedAt = LocalDateTime.now();
    }
}
