package com.sleekydz86.core.logging;

import ch.qos.logback.classic.spi.IThrowableProxy;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;

public class SensitiveThrowableMaskingConverter extends ExtendedWhitespaceThrowableProxyConverter {

    @Override
    protected String throwableProxyToString(IThrowableProxy throwableProxy) {
        return SensitiveValueMaskingConverter.mask(super.throwableProxyToString(throwableProxy));
    }
}
