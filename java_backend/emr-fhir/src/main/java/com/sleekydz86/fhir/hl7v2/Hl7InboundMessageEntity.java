package com.sleekydz86.fhir.hl7v2;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "Hl7InboundMessage")
@Table(name = "hl7_inbound_messages",
        uniqueConstraints = @UniqueConstraint(name = "uk_hl7_inbound_sender_control",
                columnNames = {"sending_app", "sending_facility", "control_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Hl7InboundMessageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "message_id")
    private Long messageId;

    @Column(name = "control_id", nullable = false, length = 20,
            columnDefinition = "VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
    private String controlId;

    @Column(name = "payload_sha256", nullable = false, length = 64)
    private String payloadSha256;

    @Column(name = "message_type", nullable = false, length = 10)
    private String messageType;

    @Column(name = "sending_app", nullable = false, length = 50)
    private String sendingApp;

    @Column(name = "sending_facility", nullable = false, length = 50)
    private String sendingFacility;

    @Column(name = "ack_code", nullable = false, length = 2)
    private String ackCode;

    @Column(name = "ack_message", nullable = false, length = 500)
    private String ackMessage;

    @Column(name = "received_by", nullable = false)
    private Long receivedBy;

    @Column(name = "received_at", nullable = false, updatable = false)
    private LocalDateTime receivedAt;

    public static Hl7InboundMessageEntity of(String controlId, String payloadSha256, String messageType,
                                             String sendingApp, String sendingFacility, String ackCode,
                                             String ackMessage, Long receivedBy) {
        Hl7InboundMessageEntity entity = new Hl7InboundMessageEntity();
        entity.controlId = controlId;
        entity.payloadSha256 = payloadSha256;
        entity.messageType = messageType;
        entity.sendingApp = sendingApp;
        entity.sendingFacility = sendingFacility;
        entity.ackCode = ackCode;
        entity.ackMessage = ackMessage;
        entity.receivedBy = receivedBy;
        entity.receivedAt = LocalDateTime.now();
        return entity;
    }
}
