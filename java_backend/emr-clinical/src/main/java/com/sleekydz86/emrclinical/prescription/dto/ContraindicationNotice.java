package com.sleekydz86.emrclinical.prescription.dto;

import lombok.Getter;

@Getter
public class ContraindicationNotice {

    private final String drugCodeA;
    private final String drugCodeB;
    private final String productNameA;
    private final String productNameB;
    private final String noticeNo;
    private final String reason;

    public ContraindicationNotice(String drugCodeA, String drugCodeB, String productNameA, String productNameB,
            String noticeNo, String reason) {
        this.drugCodeA = drugCodeA;
        this.drugCodeB = drugCodeB;
        this.productNameA = productNameA;
        this.productNameB = productNameB;
        this.noticeNo = noticeNo;
        this.reason = reason;
    }
}
