package com.sleekydz86.core.security.keycheck;

import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import com.sleekydz86.core.security.encryption.MarkedSecretConverter;
import com.sleekydz86.core.security.encryption.PassportEncryptedConverter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Session;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.type.descriptor.converter.spi.BasicValueConverter;
import org.hibernate.type.descriptor.converter.spi.JpaAttributeConverter;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Component
public class KeyCheckDataProbe {

    private static final Set<Class<?>> ENCRYPTING_CONVERTERS =
            Set.of(EncryptedStringConverter.class, PassportEncryptedConverter.class, MarkedSecretConverter.class);
    private static final String PASSPORT_VERSION_COLUMN = "passport_enc_version";

    @PersistenceContext
    private EntityManager entityManager;

    public List<EncryptedColumn> encryptedColumns() {
        SessionFactoryImplementor factory = entityManager.getEntityManagerFactory()
                .unwrap(SessionFactoryImplementor.class);
        Set<EncryptedColumn> columns = new LinkedHashSet<>();
        factory.getMappingMetamodel().forEachEntityDescriptor(persister -> collect(persister, columns));
        List<EncryptedColumn> existing = new ArrayList<>();
        for (EncryptedColumn column : columns) {
            if (!columnExists(column.table(), column.column())) {
                continue;
            }
            if (column.verifiedOnlyColumn() != null && !columnExists(column.table(), column.verifiedOnlyColumn())) {
                existing.add(new EncryptedColumn(column.table(), column.column(), column.idColumn()));
            } else {
                existing.add(column);
            }
        }
        return existing;
    }

    private void collect(EntityPersister persister, Set<EncryptedColumn> columns) {
        List<String> idColumns = new ArrayList<>();
        persister.getIdentifierMapping().forEachSelectable((index, selectable) ->
                idColumns.add(selectable.getSelectionExpression()));
        String idColumn = idColumns.size() == 1 ? idColumns.get(0) : null;
        persister.forEachSelectable((index, selectable) -> {
            BasicValueConverter<?, ?> converter = selectable.getJdbcMapping().getValueConverter();
            if (converter instanceof JpaAttributeConverter<?, ?> jpaConverter
                    && ENCRYPTING_CONVERTERS.contains(jpaConverter.getConverterJavaType().getJavaTypeClass())) {
                Class<?> type = jpaConverter.getConverterJavaType().getJavaTypeClass();
                columns.add(new EncryptedColumn(selectable.getContainingTableExpression(),
                        selectable.getSelectionExpression(), idColumn,
                        type == PassportEncryptedConverter.class ? PASSPORT_VERSION_COLUMN : null,
                        type == MarkedSecretConverter.class ? MarkedSecretConverter.MARK : null));
            }
        });
    }

    public boolean hasEncryptedPersonalData() {
        for (EncryptedColumn column : encryptedColumns()) {
            List<?> found = entityManager.createNativeQuery(
                    "SELECT 1 FROM " + column.table() + " WHERE " + column.presentCondition())
                    .setMaxResults(1)
                    .getResultList();
            if (!found.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public List<Object[]> readCiphertexts(EncryptedColumn column, Object lastId, int limit) {
        if (column.idColumn() == null) {
            throw new IllegalStateException("단일 식별자 열이 없는 암호화 열은 검증할 수 없습니다 표=" + column.table());
        }
        String where = column.presentCondition()
                + (column.verifiedOnlyColumn() == null ? "" : " AND " + column.verifiedOnlyColumn() + " IS NOT NULL");
        String sql = "SELECT " + column.idColumn() + ", " + column.ciphertext() + " FROM " + column.table()
                + " WHERE " + where + (lastId == null ? "" : " AND " + column.idColumn() + " > :lastId")
                + " ORDER BY " + column.idColumn();
        var query = entityManager.createNativeQuery(sql).setMaxResults(limit);
        if (lastId != null) {
            query.setParameter("lastId", lastId);
        }
        return query.getResultList();
    }

    @SuppressWarnings("unchecked")
    public List<Object[]> readRrnPairs(Long lastPatientNo, int limit) {
        if (!columnExists("patient", "rrn_hmac")) {
            return List.of();
        }
        return entityManager.createNativeQuery(
                "SELECT patient_no, patient_rrn, rrn_hmac FROM patient WHERE patient_rrn IS NOT NULL AND patient_rrn <> '' "
                        + "AND patient_no > :lastPatientNo ORDER BY patient_no")
                .setParameter("lastPatientNo", lastPatientNo == null ? Long.MIN_VALUE : lastPatientNo)
                .setMaxResults(limit)
                .getResultList();
    }

    @SuppressWarnings("unchecked")
    public List<String> sampleRrnCiphertexts(int limit) {
        if (!columnExists("patient", "patient_rrn")) {
            return List.of();
        }
        return entityManager.createNativeQuery(
                "SELECT patient_rrn FROM patient WHERE patient_rrn IS NOT NULL AND patient_rrn <> '' "
                        + "ORDER BY patient_no")
                .setMaxResults(limit)
                .getResultList();
    }

    private boolean columnExists(String table, String column) {
        return entityManager.unwrap(Session.class).doReturningWork(connection ->
                columnExists(connection, table, column)
                        || columnExists(connection, table.toUpperCase(), column.toUpperCase()));
    }

    private boolean columnExists(Connection connection, String table, String column) throws SQLException {
        DatabaseMetaData metaData = connection.getMetaData();
        try (ResultSet columns = metaData.getColumns(connection.getCatalog(), connection.getSchema(), table, column)) {
            return columns.next();
        }
    }
}
