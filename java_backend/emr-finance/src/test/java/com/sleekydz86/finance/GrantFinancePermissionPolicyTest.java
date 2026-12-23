package com.sleekydz86.finance;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import com.sleekydz86.finance.permission.grant.GrantFinancePermissionPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class GrantFinancePermissionPolicyTest {

    @Test
    @DisplayName("부여가 없는 동작은 거부하고 부여가 확인된 동작만 허용한다")
    void allowsOnlyGrantedActions() {
        // given
        FinancePermissionService service = mock(FinancePermissionService.class);
        doThrow(new ForbiddenException("권한 없음")).when(service).require(1L, FinancePermission.FEE_REFUND);
        GrantFinancePermissionPolicy policy = new GrantFinancePermissionPolicy(service);

        // when
        boolean refund = policy.canRefundFee(1L);
        boolean cancel = policy.canCancelFee(1L);

        // then
        assertThat(refund).isFalse();
        assertThat(cancel).isTrue();
    }
}
