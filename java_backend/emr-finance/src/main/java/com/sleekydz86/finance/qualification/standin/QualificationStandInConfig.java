package com.sleekydz86.finance.qualification.standin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

@Configuration
@ConditionalOnProperty(name = "qualification.stand-in.enabled", havingValue = "true")
public class QualificationStandInConfig {

    private static final Set<String> ALLOWED = Set.of("local", "dev", "test");

    @Bean(initMethod = "start", destroyMethod = "stop")
    QualificationStandInServer qualificationStandInServer(@Value("${qualification.mock-api-url}") String baseUrl,
                                                          Environment environment) {
        List<String> profiles = Arrays.asList(environment.getActiveProfiles());
        if (profiles.isEmpty() || !ALLOWED.containsAll(profiles)) {
            throw new IllegalStateException("자격 조회 대역은 프로필이 local 이나 dev 나 test 일 때만 켤 수 있습니다.");
        }
        return new QualificationStandInServer(baseUrl);
    }
}
