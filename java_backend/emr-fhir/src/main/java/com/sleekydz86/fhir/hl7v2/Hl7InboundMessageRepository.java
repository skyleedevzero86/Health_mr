package com.sleekydz86.fhir.hl7v2;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface Hl7InboundMessageRepository extends JpaRepository<Hl7InboundMessageEntity, Long> {

    Optional<Hl7InboundMessageEntity> findBySendingAppAndSendingFacilityAndControlId(
            String sendingApp, String sendingFacility, String controlId);
}
