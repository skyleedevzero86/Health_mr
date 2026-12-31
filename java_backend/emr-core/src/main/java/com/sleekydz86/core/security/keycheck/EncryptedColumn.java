package com.sleekydz86.core.security.keycheck;

public record EncryptedColumn(String table, String column, String idColumn, String verifiedOnlyColumn, String mark) {

    public EncryptedColumn(String table, String column, String idColumn) {
        this(table, column, idColumn, null, null);
    }

    public EncryptedColumn(String table, String column, String idColumn, String verifiedOnlyColumn) {
        this(table, column, idColumn, verifiedOnlyColumn, null);
    }

    String presentCondition() {
        return mark == null ? column + " IS NOT NULL AND " + column + " <> ''" : column + " LIKE '" + mark + "%'";
    }

    String ciphertext() {
        return mark == null ? column : "SUBSTRING(" + column + ", " + (mark.length() + 1) + ")";
    }
}
