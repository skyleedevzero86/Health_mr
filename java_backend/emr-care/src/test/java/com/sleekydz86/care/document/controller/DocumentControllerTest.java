package com.sleekydz86.care.document.controller;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.service.DocumentContent;
import com.sleekydz86.care.document.service.DocumentService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import com.sleekydz86.core.file.document.print.DocumentPrintLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class DocumentControllerTest {

    private static final byte[] PDF = "%PDF-1.7 body".getBytes(StandardCharsets.US_ASCII);

    private final DocumentService documentService = mock(DocumentService.class);
    private final DocumentPrintLog printLog = mock(DocumentPrintLog.class);
    private final DocumentController controller = new DocumentController(documentService, printLog);
    private final AuthInterceptor authInterceptor = new AuthInterceptor();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        HandlerMethodArgumentResolver authUser = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthUser.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return 9L;
            }
        };
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(authUser)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("올리면 201과 문서 번호와 해시를 돌려준다")
    void uploadReturnsCreated() throws Exception {
        // given
        MedicalDocumentEntity document = MedicalDocumentEntity.create("T001", 100L, null, "SCAN", 9L);
        ReflectionTestUtils.setField(document, "documentId", 1L);
        DocumentVersionEntity version = DocumentVersionEntity.of(document, 1, "a".repeat(64), "key", "application/pdf", PDF.length, 9L);
        when(documentService.upload(eq(100L), any(), eq("SCAN"), eq("application/pdf"), any(), eq(9L))).thenReturn(version);

        // when
        MvcResult result = mockMvc.perform(post("/api/documents")
                .param("patientNo", "100").param("documentType", "SCAN")
                .contentType("application/pdf; charset=UTF-8").content(PDF)).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getContentAsString()).contains("\"documentId\":1").contains("a".repeat(64));
    }

    @Test
    @DisplayName("읽으면 파일 종류와 내려받기 헤더와 nosniff가 붙는다")
    void readSetsSafeHeaders() throws Exception {
        // given
        when(documentService.read(anyLong(), eq(1L), any(), any())).thenReturn(new DocumentContent(PDF, "application/pdf", 2));

        // when
        MvcResult result = mockMvc.perform(get("/api/documents/1")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(PDF);
        assertThat(result.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(result.getResponse().getHeader("Content-Disposition")).startsWith("attachment");
        verify(printLog).recordFile("의료 문서 1번 버전 2", "application/pdf");
        assertThat(result.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @ParameterizedTest
    @CsvSource({
            "upload,MEDICAL_RECORDS,true", "upload,STAFF,true", "upload,ADMIN,true",
            "upload,DOCTOR,false", "upload,NURSE,false", "upload,GUEST,false",
            "uploadNewVersion,MEDICAL_RECORDS,true", "uploadNewVersion,NURSE,false",
            "read,DOCTOR,true", "read,NURSE,true", "read,MEDICAL_RECORDS,true", "read,ADMIN,true",
            "list,DOCTOR,true", "list,NURSE,true", "list,MEDICAL_RECORDS,true", "list,STAFF,false", "list,PHARMACIST,false",
            "discard,MEDICAL_RECORDS,true", "discard,ADMIN,true", "discard,DOCTOR,false", "discard,NURSE,false", "discard,STAFF,false",
            "read,STAFF,false", "read,PHARMACIST,false", "read,GUEST,false"
    })
    @DisplayName("역할별로 올리기와 읽기 허용 여부가 권한 표와 같다")
    void rolesFollowPermissionTable(String method, String role, boolean allowed) throws Exception {
        // given
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        java.lang.reflect.Method target = java.util.Arrays.stream(DocumentController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        boolean result = authInterceptor.preHandle(new MockHttpServletRequest("POST", "/api/documents"), response,
                new HandlerMethod(controller, target));

        // then
        assertThat(result).isEqualTo(allowed);
        if (!allowed) {
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                    .isEqualTo("본문 없음 권한이 없습니다.");
        }
    }
}
