package com.sleekydz86.core.testsupport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class ContextH2DatabaseNamePostProcessorTest {

    private static final String URL = "spring.datasource.mysql.url";
    private static final String JDBC_URL = "spring.datasource.mysql.jdbc-url";

    @Test
    @DisplayName("설정 파일에 접미사 자리가 없어도 컨텍스트마다 다른 H2 이름을 쓰고 한 컨텍스트 안에서는 같다")
    void isolatesUrlWithoutPlaceholder() {
        // given
        MockEnvironment first = environment("jdbc:h2:mem:sample;MODE=MySQL");
        MockEnvironment second = environment("jdbc:h2:mem:sample;MODE=MySQL");

        // when
        process(first);
        process(second);

        // then
        assertThat(first.getProperty(URL)).matches("jdbc:h2:mem:sample_ctx\\d+;MODE=MySQL");
        assertThat(first.getProperty(JDBC_URL)).isEqualTo(first.getProperty(URL));
        assertThat(second.getProperty(URL)).isNotEqualTo(first.getProperty(URL));
    }

    @Test
    @DisplayName("설정 파일에 접미사 자리가 있으면 접미사를 한 번만 붙인다")
    void keepsPlaceholderUrlSingleSuffix() {
        // given
        MockEnvironment environment = environment("jdbc:h2:mem:sample${emr.test.h2-suffix:};MODE=MySQL");

        // when
        process(environment);

        // then
        assertThat(environment.getProperty(URL)).matches("jdbc:h2:mem:sample_ctx\\d+;MODE=MySQL");
    }

    @Test
    @DisplayName("MySQL 주소와 시험이 아닌 프로필의 주소는 바꾸지 않는다")
    void leavesOtherUrlsUntouched() {
        // given
        MockEnvironment mysql = environment("jdbc:mysql://localhost:1/sample");
        MockEnvironment other = environment("jdbc:h2:mem:sample;MODE=MySQL");
        other.setActiveProfiles("local");

        // when
        process(mysql);
        process(other);

        // then
        assertThat(mysql.getProperty(URL)).isEqualTo("jdbc:mysql://localhost:1/sample");
        assertThat(other.getProperty(URL)).isEqualTo("jdbc:h2:mem:sample;MODE=MySQL");
    }

    private MockEnvironment environment(String url) {
        MockEnvironment environment = new MockEnvironment().withProperty(URL, url).withProperty(JDBC_URL, url);
        environment.setActiveProfiles("test");
        return environment;
    }

    private void process(MockEnvironment environment) {
        new ContextH2DatabaseNamePostProcessor().postProcessEnvironment(environment, new SpringApplication());
    }
}
