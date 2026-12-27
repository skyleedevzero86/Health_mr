package com.sleekydz86.core.file.document;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ListDocumentServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 27);
    private static final ListDocument CHECK_INS = new ListDocument("접수 내역", "CheckIn", "select c.id, c.name from CheckIn c",
            List.of(DocumentColumn.center("접수번호", 20), DocumentColumn.center("환자명", 20)), Map.of());
    private static final ListDocumentRequest REQUEST = new ListDocumentRequest(7L, DocumentFormat.XLSX, DocumentPeriod.of(DAY, DAY),
            Map.of(), "전체", "재내원 확인");

    private final EntityManager entityManager = mock(EntityManager.class);
    private final AuditService auditService = mock(AuditService.class);
    private final ListDocumentService service = new ListDocumentService(entityManager, auditService);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void oneRowInOwnInstitution() {
        TenantContext.setTenantId("T001");
        TypedQuery<Object[]> query = mock(TypedQuery.class);
        when(entityManager.createQuery(anyString(), any(Class.class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.setMaxResults(anyInt())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.<Object[]>of(new Object[] {1L, "환자가"}));
    }

    @AfterEach
    void clearInstitution() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("목록 문서를 만들 때 누가 어떤 조건으로 받았는지 기록한다")
    void recordsReaderAndCondition() {
        // given
        String target = "export:xlsx:date-range:2026-12-27~2026-12-27";

        // when
        DocumentTable table = service.read(CHECK_INS, REQUEST);

        // then
        verify(auditService).logRead(7L, "CheckIn", target, "재내원 확인");
        assertThat(table.rows()).hasSize(1);
    }

    @Test
    @DisplayName("조회 기록을 남기지 못하면 목록 문서를 내보내지 않고 오류를 그대로 알린다")
    void sendsNothingWhenReadIsNotRecorded() {
        // given
        MockHttpServletResponse response = new MockHttpServletResponse();
        doThrow(new IllegalStateException("조회 기록 저장 실패")).when(auditService).logRead(any(), any(), any(), any());

        // when
        Throwable refused = catchThrowable(() -> new DocumentExporter()
                .send(service.read(CHECK_INS, REQUEST), DocumentFormat.XLSX, "접수 내역", response));

        // then
        assertThat(refused).isInstanceOf(IllegalStateException.class).hasMessage("조회 기록 저장 실패");
        assertThat(response.getContentAsByteArray()).isEmpty();
        assertThat(response.getHeaderNames()).isEmpty();
    }
}
