package com.sleekydz86.core.security.keycheck;

public record EncryptedColumn(String table, String column, String idColumn, String verifiedOnlyColumn) {

    public EncryptedColumn(String table, String column, String idColumn) {
        this(table, column, idColumn, null);
    }
}
