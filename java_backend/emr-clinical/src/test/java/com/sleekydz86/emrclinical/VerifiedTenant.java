package com.sleekydz86.emrclinical;

import com.sleekydz86.core.tenant.TenantContext;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class VerifiedTenant implements BeforeEachCallback, AfterEachCallback {

    public static final String INSTITUTION = "T001";

    @Override
    public void beforeEach(ExtensionContext context) {
        TenantContext.setTenantId(INSTITUTION);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        TenantContext.clear();
    }

    public static ExecutorService pool(int threads) {
        return Executors.newFixedThreadPool(threads, task -> new Thread(() -> {
            TenantContext.setTenantId(INSTITUTION);
            try {
                task.run();
            } finally {
                TenantContext.clear();
            }
        }));
    }
}
