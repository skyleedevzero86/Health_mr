package com.sleekydz86.app.openapi;

import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.core.jackson.TypeNameResolver;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class OpenApiConfig {

    static final String BEARER = "bearerAuth";

    static {
        SpringDocUtils.getConfig().addAnnotationsToIgnore(AuthUser.class);
    }

    @Bean
    public OpenAPI healthMrOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Health MR API").version("v1").description("""
                        여러 병원이 함께 쓰는 전자의무기록 시스템의 API 문서

                        1. 인증의 로그인을 실행해 accessToken 을 받는다
                        2. 위쪽 Authorize 에 그 값을 넣는다. Bearer 는 적지 않는다
                        3. 요청은 토큰에 든 병원의 자료만 다룬다
                        """))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                        .description("로그인해서 받은 액세스 토큰")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    @Bean
    public TypeNameResolver nestedTypeNameResolver() {
        return new NestedTypeNameResolver();
    }

    @Bean
    public io.swagger.v3.core.jackson.ModelResolver modelResolver(
            org.springdoc.core.providers.ObjectMapperProvider mapperProvider, TypeNameResolver nestedTypeNameResolver) {
        return new io.swagger.v3.core.jackson.ModelResolver(mapperProvider.jsonMapper(), nestedTypeNameResolver);
    }

    @Bean
    public ApiTerms apiTerms() {
        return ApiTerms.load();
    }

    @Bean
    public GlobalOperationCustomizer accessAndErrorDescriber() {
        return new AccessAndErrorDescriber();
    }

    @Bean
    public OpenApiCustomizer termDescriber(ApiTerms terms) {
        return terms::describe;
    }

    static final class NestedTypeNameResolver extends TypeNameResolver {

        @Override
        protected String nameForClass(Class<?> type, Set<Options> options) {
            String name = super.nameForClass(type, options);
            Class<?> outer = type.getEnclosingClass();
            return outer == null ? name : outer.getSimpleName() + "." + name;
        }
    }
}
