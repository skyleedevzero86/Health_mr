package com.sleekydz86.fhir.hl7v2.mllp;

import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.fhir.hl7v2.Hl7v2Controller;
import com.sleekydz86.fhir.hl7v2.Hl7v2InboundService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

@Configuration
@ConditionalOnProperty(name = "interop.mllp.enabled", havingValue = "true")
@EnableConfigurationProperties(MllpProperties.class)
public class MllpConfig {

    @Bean
    MllpSenderGate mllpSenderGate(MllpProperties properties, Hl7v2InboundService inboundService, UserRepository userRepository,
                                  InstitutionService institutionService) {
        return new MllpSenderGate(properties.senders(), inboundService, userRepository, institutionService);
    }

    @Bean(destroyMethod = "close")
    MllpServer mllpServer(MllpProperties properties, MllpSenderGate gate) throws IOException {
        return new MllpServer(properties.port(), gate, Hl7v2Controller.MAX_BODY_BYTES, properties.readTimeoutMillis(),
                properties.maxConnections(), properties.maxLifetimeMillis());
    }
}
