package com.sleekydz86.core.notification.service;

import org.springframework.mail.MailSendException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class EmailDeliveryException extends RuntimeException {

    private static final int MAX_DEPTH = 5;
    private static final Pattern SMTP_CODE = Pattern.compile("^([45]\\d{2}(?:[ -][45]\\.\\d{1,3}\\.\\d{1,3})?)(?=[ -])");

    EmailDeliveryException(String message, Throwable origin) {
        super(message + ". 원인=" + causeTypes(origin));
        setStackTrace(origin.getStackTrace());
    }

    private static String causeTypes(Throwable origin) {
        if (origin instanceof EmailDeliveryException) {
            return origin.getMessage();
        }
        StringBuilder types = new StringBuilder(describe(origin));
        Throwable cause = origin.getCause();
        if (origin instanceof MailSendException sendFailure && sendFailure.getMessageExceptions() != null
                && sendFailure.getMessageExceptions().length > 0) {
            cause = sendFailure.getMessageExceptions()[0];
        }
        for (int depth = 0; cause != null && depth < MAX_DEPTH; depth++) {
            types.append(" < ").append(describe(cause));
            cause = cause.getCause();
        }
        return types.toString();
    }

    private static String describe(Throwable thrown) {
        Matcher code = SMTP_CODE.matcher(thrown.getMessage() == null ? "" : thrown.getMessage());
        return thrown.getClass().getSimpleName() + (code.find() ? " " + code.group(1) : "");
    }
}
