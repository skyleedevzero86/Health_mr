package com.sleekydz86.app.openapi;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ApiDocumentSwitchTest {

    @ParameterizedTest(name = "환경 {0} 켜기 값 {1} 결과 {2}")
    @CsvSource({"local,true,true", "dev,true,true", "local;clickhouse,true,true", "local,TRUE,true",
            "local,,false", "dev,false,false", "local,yes,false",
            "prod,true,false", "prod;local,true,false", "dev;prod,true,false", "staging,true,false",
            "test,true,false", "clickhouse,true,false", "Local,true,false", ",true,false"})
    @DisplayName("문서는 로컬이나 개발 환경에서 켜기 값을 넣었을 때만 열리고 다른 설정으로 덮어쓸 수 없다")
    void opensOnlyInDevelopment(String profiles, String value, boolean expected) {
        // given
        MockEnvironment environment = new MockEnvironment()
                .withProperty("springdoc.api-docs.enabled", "true").withProperty("springdoc.swagger-ui.enabled", "true");
        if (profiles != null) {
            environment.setActiveProfiles(profiles.split(";"));
        }
        if (value != null) {
            environment.setProperty("SWAGGER_ENABLED", value);
        }

        // when
        ApiDocumentSwitch documentSwitch = new ApiDocumentSwitch();
        documentSwitch.setEnvironment(environment);
        String[] imported = documentSwitch.selectImports(null);

        // then
        assertThat(imported).containsExactly((expected ? OpenApiConfig.class : ClosedApiDocumentFilter.class).getName());
        assertThat(environment.getProperty("springdoc.api-docs.enabled", Boolean.class)).isEqualTo(expected);
        assertThat(environment.getProperty("springdoc.swagger-ui.enabled", Boolean.class)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/api-docs", "/api-docs.yaml", "/api-docs/swagger-config", "/%61pi-docs", "/swagger", "/swagger-ui",
            "/swagger-ui.html", "/swagger-ui/index.html", "/v3/api-docs", "/v3/api-docs.yaml", "/webjars/swagger-ui/index.html"})
    @DisplayName("꺼진 동안 문서 주소는 404 로 끝나고 뒤로 넘어가지 않는다")
    void closedPathsAnswerNotFound(String path) throws Exception {
        // given
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        // when
        new ClosedApiDocumentFilter().doFilter(new MockHttpServletRequest("GET", path), response, chain);

        // then
        assertThat(response.getStatus()).isEqualTo(404);
        verify(chain, never()).doFilter(any(), any());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/api/patient", "/api/treatment/inpatient/treatment/1", "/api/none", "/api-documents", "/swagger-uix"})
    @DisplayName("문서가 아닌 주소는 그대로 지나간다")
    void otherPathsPassThrough(String path) throws Exception {
        // given
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        // when
        new ClosedApiDocumentFilter().doFilter(new MockHttpServletRequest("GET", path), response, chain);

        // then
        assertThat(response.getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }
}
