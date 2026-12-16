package com.sleekydz86.care.consent.dto;

public record IssueRequest(Long patientNo, Long treatmentId, String templateCode) {
}
