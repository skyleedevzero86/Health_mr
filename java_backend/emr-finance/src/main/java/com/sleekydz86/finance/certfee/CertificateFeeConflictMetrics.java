package com.sleekydz86.finance.certfee;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class CertificateFeeConflictMetrics {

    public static final String METER = "certfee.bill.conflict";
    public static final String STAGE_READ = "read";
    public static final String STAGE_WRITE = "write";
    public static final String KIND_DUPLICATE_ACTIVE = "duplicate_active";
    public static final String KIND_DUPLICATE_KEY = "duplicate_key";

    private final MeterRegistry registry;

    public CertificateFeeConflictMetrics(ObjectProvider<MeterRegistry> registryProvider) {
        this.registry = registryProvider.getIfAvailable(SimpleMeterRegistry::new);
    }

    public void record(String kind, String stage) {
        registry.counter(METER, "kind", kind, "stage", stage).increment();
    }

    public double count(String kind, String stage) {
        return registry.counter(METER, "kind", kind, "stage", stage).count();
    }
}
