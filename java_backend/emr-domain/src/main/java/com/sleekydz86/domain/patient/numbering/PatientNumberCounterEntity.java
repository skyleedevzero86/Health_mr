package com.sleekydz86.domain.patient.numbering;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "PatientNumberCounter")
@Table(name = "patient_number_counter")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PatientNumberCounterEntity {

    public static final String PATIENT = "patient";
    public static final long MAX_VALUE = 99_999_999L;

    @Id
    @Column(name = "counter_name", length = 40)
    private String counterName;

    @Column(name = "current_value", nullable = false)
    private Long currentValue;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static PatientNumberCounterEntity start(String counterName, long currentValue) {
        PatientNumberCounterEntity counter = new PatientNumberCounterEntity();
        counter.counterName = counterName;
        counter.currentValue = currentValue;
        counter.updatedAt = LocalDateTime.now();
        return counter;
    }

    public long issueNext() {
        if (currentValue >= MAX_VALUE) {
            throw new IllegalStateException("환자 번호 발급 한도에 도달해 등록을 멈춥니다.");
        }
        currentValue = currentValue + 1;
        updatedAt = LocalDateTime.now();
        return currentValue;
    }
}
