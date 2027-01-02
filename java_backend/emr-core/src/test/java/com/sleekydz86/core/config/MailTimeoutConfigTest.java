package com.sleekydz86.core.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class MailTimeoutConfigTest {

    private final ApplicationContextRunner app = new ApplicationContextRunner().withUserConfiguration(MailTimeoutConfig.class);

    @Test
    @DisplayName("메일 제한 시간이 없으면 연결 5초와 응답 10초와 쓰기 10초를 넣고 이미 정한 값은 바꾸지 않는다")
    void onlyMissingLimitsAreFilled() {
        // given
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.getJavaMailProperties().setProperty("mail.smtp.timeout", "3000");

        // when
        app.withBean(JavaMailSenderImpl.class, () -> sender).run(context -> assertThat(context).hasNotFailed());

        // then
        assertThat(sender.getJavaMailProperties()).containsEntry("mail.smtp.connectiontimeout", "5000")
                .containsEntry("mail.smtp.timeout", "3000").containsEntry("mail.smtp.writetimeout", "10000");
    }

    @Test
    @DisplayName("연결만 받고 답하지 않는 메일 서버를 끝없이 기다리지 않고 오류로 끝낸다")
    void silentServerEndsWithError() throws Exception {
        // given
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.getJavaMailProperties().setProperty("mail.smtp.timeout", "500");
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setTo("patient@example.com");

        // when & then
        try (ServerSocket silent = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            sender.setHost("127.0.0.1");
            sender.setPort(silent.getLocalPort());
            app.withBean(JavaMailSenderImpl.class, () -> sender).run(context -> assertThat(context).hasNotFailed());
            assertTimeoutPreemptively(Duration.ofSeconds(10),
                    () -> assertThatThrownBy(() -> sender.send(mail)).isInstanceOf(MailException.class));
        }
    }

    @Test
    @DisplayName("메일 발송기가 없는 환경에서도 서버가 켜진다")
    void startsWithoutMailSender() {
        // given
        ApplicationContextRunner withoutMail = app;

        // when & then
        withoutMail.run(context -> assertThat(context).hasNotFailed());
    }
}
