package com.sleekydz86.core.file.document;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ListDocumentService {

    public static final int MAX_ROWS = 3000;

    private final EntityManager entityManager;
    private final AuditService auditService;

    @Transactional
    public DocumentTable read(ListDocument list, ListDocumentRequest request) {
        DocumentPeriod period = request.period();
        TypedQuery<Object[]> query = entityManager.createQuery(list.query(), Object[].class)
                .setParameter("inttCd", TenantContext.requireTenantId())
                .setParameter("start", period.start().atStartOfDay())
                .setParameter("end", period.end().plusDays(1).atStartOfDay());
        request.filters().forEach(query::setParameter);
        List<Object[]> rows = query.setMaxResults(MAX_ROWS + 1).getResultList();
        if (rows.size() > MAX_ROWS) {
            throw new ValidationException(String.format("한 번에 %,d건까지만 문서로 만들 수 있습니다. 기간을 줄여 주세요.", MAX_ROWS));
        }
        auditService.logRead(request.userId(), list.entityType(), request.auditTarget(), request.reason());
        return new DocumentTable(period.name() + " " + list.title(), request.condition(),
                String.format("[총 %,d건]", rows.size()), list.columns(), rows.stream().map(list::cells).toList(), null, null);
    }
}
