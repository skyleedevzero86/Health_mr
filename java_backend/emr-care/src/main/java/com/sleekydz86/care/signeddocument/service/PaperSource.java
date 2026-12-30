package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;

public interface PaperSource {

    SignedDocumentKind kind();

    void lock(Long sourceId);

    PaperDraft draft(Long sourceId);
}
