package com.sleekydz86.emrclinical.prescription.dur.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "drug_code_mapping",
        uniqueConstraints = @UniqueConstraint(name = "uk_drug_code_mapping_pair", columnNames = {"item_seq", "product_code"}),
        indexes = @Index(name = "idx_drug_code_mapping_product", columnList = "product_code"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DrugCodeMappingEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "mapping_id")
    private Long id;

    @Column(name = "item_seq", nullable = false, length = 9)
    private String itemSeq;

    @Column(name = "product_code", nullable = false, length = 9)
    private String productCode;

    @Column(name = "cancelled", nullable = false)
    private boolean cancelled;
}
