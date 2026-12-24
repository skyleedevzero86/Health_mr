package com.sleekydz86.app.testsupport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class AppTestDefaultsPostProcessorTest {

    private final AppTestDefaultsPostProcessor processor = new AppTestDefaultsPostProcessor();

    @Test
    @DisplayName("시험 프로필에서 설정이 없을 때만 시험 기본값을 채운다")
    void fillsMissingValuesInTestProfile() {
        // given
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");

        // when
        processor.postProcessEnvironment(environment, new SpringApplication());

        // then
        assertThat(environment.getProperty("minio.endpoint")).isEqualTo("http://127.0.0.1:1");
    }

    @Test
    @DisplayName("이미 있는 설정은 시험 기본값이 덮어쓰지 않는다")
    void keepsExistingValue() {
        // given
        MockEnvironment environment = new MockEnvironment().withProperty("minio.endpoint", "http://existing:9000");
        environment.setActiveProfiles("test");

        // when
        processor.postProcessEnvironment(environment, new SpringApplication());

        // then
        assertThat(environment.getProperty("minio.endpoint")).isEqualTo("http://existing:9000");
    }

    @Test
    @DisplayName("운영 프로필과 프로필이 없는 실행에는 시험 기본값이 들어가지 않는다")
    void ignoresOtherProfiles() {
        // given
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");
        MockEnvironment none = new MockEnvironment();

        // when
        processor.postProcessEnvironment(prod, new SpringApplication());
        processor.postProcessEnvironment(none, new SpringApplication());

        // then
        assertThat(prod.containsProperty("minio.endpoint")).isFalse();
        assertThat(none.containsProperty("minio.endpoint")).isFalse();
    }
}
