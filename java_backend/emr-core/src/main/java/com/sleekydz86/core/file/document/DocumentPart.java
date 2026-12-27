package com.sleekydz86.core.file.document;

public sealed interface DocumentPart permits DocumentTable, DocumentChart {

    double height(double width);
}
