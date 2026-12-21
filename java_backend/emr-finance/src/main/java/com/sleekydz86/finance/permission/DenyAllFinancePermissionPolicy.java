package com.sleekydz86.finance.permission;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DenyAllFinancePermissionPolicy {

    @Bean
    @ConditionalOnMissingBean(FinancePermissionPolicy.class)
    public FinancePermissionPolicy defaultFinancePermissionPolicy() {
        return new FinancePermissionPolicy() {
            @Override
            public boolean canWaiveFee(Long userId) {
                return false;
            }

            @Override
            public boolean canRefundFee(Long userId) {
                return false;
            }

            @Override
            public boolean canGrantExceptionPass(Long userId) {
                return false;
            }

            @Override
            public boolean canManagePolicy(Long userId) {
                return false;
            }

            @Override
            public boolean canCancelFee(Long userId) {
                return false;
            }

            @Override
            public boolean canViewVehicleNumber(Long userId) {
                return false;
            }
        };
    }
}
