package com.sleekydz86.finance.payment.service;

public interface PaymentChangeListener {

    void cancelledOrRefunded(Long actorId, Long paymentId, String reason);

    void feesChanged(Long actorId, Long treatmentId, String reason);
}
