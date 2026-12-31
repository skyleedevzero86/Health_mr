package com.sleekydz86.support.examination.journal.service;

public interface ExaminationConfirmListener {

    void unconfirmed(Long actorId, Long treatmentId, String reason);
}
