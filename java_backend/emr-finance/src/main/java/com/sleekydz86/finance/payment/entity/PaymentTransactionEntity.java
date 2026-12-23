package com.sleekydz86.finance.payment.entity;

import com.sleekydz86.finance.type.PaymentMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "payment_transaction", uniqueConstraints = @UniqueConstraint(
        name = "uk_payment_transaction_request", columnNames = {"payment_id", "request_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentTransactionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "transaction_id")
    private Long transactionId;

    @Column(name = "intt_cd", length = 10, updatable = false)
    private String institutionCode;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private Long paymentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false, length = 10, updatable = false)
    private PaymentTransactionType type;

    @Column(name = "amount", nullable = false, updatable = false)
    private Long amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 20, updatable = false)
    private PaymentMethod method;

    @Column(name = "approval_number", length = 50, updatable = false)
    private String approvalNumber;

    @Column(name = "request_key", length = 100, updatable = false)
    private String requestKey;

    @Column(name = "actor_id", updatable = false)
    private Long actorId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Builder
    private PaymentTransactionEntity(String institutionCode, Long paymentId, PaymentTransactionType type, Long amount,
                                     PaymentMethod method, String approvalNumber, String requestKey, Long actorId,
                                     LocalDateTime occurredAt) {
        this.institutionCode = institutionCode;
        this.paymentId = paymentId;
        this.type = type;
        this.amount = amount;
        this.method = method;
        this.approvalNumber = approvalNumber;
        this.requestKey = requestKey;
        this.actorId = actorId;
        this.createdAt = occurredAt != null ? occurredAt : LocalDateTime.now();
    }
}
