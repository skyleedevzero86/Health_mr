package com.sleekydz86.emrclinical.prescription.dur.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Entity
@Table(name = "dur_contraindication", indexes = {
        @Index(name = "idx_dur_contraindication_a_b", columnList = "product_code_a,product_code_b"),
        @Index(name = "idx_dur_contraindication_b", columnList = "product_code_b")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DurContraindicationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "dur_id")
    private Long id;

    @Column(name = "product_code_a", nullable = false, length = 9)
    private String productCodeA;

    @Column(name = "product_code_b", nullable = false, length = 9)
    private String productCodeB;

    @Column(name = "product_code_a_raw", nullable = false, length = 20)
    private String productCodeARaw;

    @Column(name = "product_code_b_raw", nullable = false, length = 20)
    private String productCodeBRaw;

    @Column(name = "product_name_a", length = 200)
    private String productNameA;

    @Column(name = "product_name_b", length = 200)
    private String productNameB;

    @Column(name = "notice_no", length = 20)
    private String noticeNo;

    @Column(name = "applied_date")
    private LocalDate appliedDate;

    @Column(name = "reason", length = 500)
    private String reason;
}
