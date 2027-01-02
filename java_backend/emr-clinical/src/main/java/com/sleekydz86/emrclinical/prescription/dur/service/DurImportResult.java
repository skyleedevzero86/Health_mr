package com.sleekydz86.emrclinical.prescription.dur.service;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class DurImportResult {

    private final String mappingFile;
    private final int mappingRowsRead;
    private final int mappingPairs;
    private final int mappingSkippedNoProductCode;
    private final int mappingSkippedInvalid;
    private final String contraindicationFile;
    private final int contraindicationRowsRead;
    private final int contraindicationInserted;
    private final int contraindicationSkippedInvalid;
    private final int paddedCodes;
    private final int mappingRemoved;
    private final int contraindicationDuplicates;
    private final int contraindicationRemoved;
}
