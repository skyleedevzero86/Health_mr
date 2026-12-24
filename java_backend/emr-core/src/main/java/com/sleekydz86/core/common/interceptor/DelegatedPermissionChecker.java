package com.sleekydz86.core.common.interceptor;

public interface DelegatedPermissionChecker {

    boolean holdsAll(Long userId, String... permissions);
}
