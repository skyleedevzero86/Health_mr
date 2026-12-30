package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.core.file.document.PaperSheet;

import java.util.List;

public record PaperDraft(Long doctorId, Long patientNo, PaperSheet sheet, List<String> problems) {
}
