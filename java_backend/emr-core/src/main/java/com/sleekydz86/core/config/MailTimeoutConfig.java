package com.sleekydz86.core.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Map;
import java.util.Properties;

@Configuration
public class MailTimeoutConfig {

    private static final Map<String, String> LIMITS = Map.of(
            "mail.smtp.connectiontimeout", "5000",
            "mail.smtp.timeout", "10000",
            "mail.smtp.writetimeout", "10000");

    public MailTimeoutConfig(ObjectProvider<JavaMailSenderImpl> senders) {
        senders.forEach(sender -> limit(sender.getJavaMailProperties()));
    }

    static void limit(Properties mail) {
        if (mail != null) {
            LIMITS.forEach(mail::putIfAbsent);
        }
    }
}
