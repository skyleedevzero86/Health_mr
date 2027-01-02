package com.sleekydz86.care.consent.dto;

import java.util.Map;

public record SignRequest(String signerType, String signerName, String signerRelation,
                          Map<String, Boolean> checks, String signaturePngBase64, String contentSha256) {
}
