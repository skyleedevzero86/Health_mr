package com.sleekydz86.emrclinical.diagnosis.numbering;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "DiagnosisCertificateCounter")
@Table(name = "diagnosis_certificate_counter")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DiagnosisCertificateCounterEntity {

    public static final int MAX_VALUE = 99_999;

    @Id
    @Column(name = "counter_key", length = 40)
    private String counterKey;

    @Column(name = "current_value", nullable = false)
    private Integer currentValue;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static DiagnosisCertificateCounterEntity start(String counterKey) {
        DiagnosisCertificateCounterEntity counter = new DiagnosisCertificateCounterEntity();
        counter.counterKey = counterKey;
        counter.currentValue = 0;
        counter.updatedAt = LocalDateTime.now();
        return counter;
    }

    public int issueNext() {
        if (currentValue >= MAX_VALUE) {
            throw new IllegalStateException("진단서 번호 일일 발급 한도에 도달해 발급을 멈춥니다.");
        }
        currentValue = currentValue + 1;
        updatedAt = LocalDateTime.now();
        return currentValue;
    }
}
