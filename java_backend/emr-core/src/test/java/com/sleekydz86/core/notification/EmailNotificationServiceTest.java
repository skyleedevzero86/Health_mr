package com.sleekydz86.core.notification;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.notification.service.EmailNotificationService;
import com.sleekydz86.core.notification.service.NotificationTemplateService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("메일 발송 기록에 받는 사람 주소가 남지 않는다")
class EmailNotificationServiceTest {

    private static final String ADDRESS = "hana.kim@example.com";

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final NotificationTemplateService templates = mock(NotificationTemplateService.class);
    private final EmailNotificationService service = new EmailNotificationService(mailSender, templates);
    private final Logger logger = (Logger) LoggerFactory.getLogger(EmailNotificationService.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attach() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
    }

    private String logs() {
        return appender.list.stream()
                .map(e -> e.getFormattedMessage() + "\n" + (e.getThrowableProxy() == null ? "" : ThrowableProxyUtil.asString(e.getThrowableProxy())))
                .collect(Collectors.joining("\n"));
    }

    private static String printed(Throwable thrown) {
        StringWriter out = new StringWriter();
        thrown.printStackTrace(new PrintWriter(out));
        return out.toString();
    }

    private void refuseMail() {
        doThrow(new MailSendException("보내지 못함", new IllegalStateException("550 No such user " + ADDRESS)))
                .when(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("성공하면 원래 주소로 보내고 기록에는 주소가 없다")
    void successLogHasNoAddress() {
        // given
        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);

        // when
        service.send(ADDRESS, "예약 안내", "내용");

        // then
        verify(mailSender).send(sent.capture());
        assertThat(sent.getValue().getTo()).containsExactly(ADDRESS);
        assertThat(sent.getValue().getSubject()).isEqualTo("예약 안내");
        assertThat(sent.getValue().getText()).isEqualTo("내용");
        assertThat(logs()).contains("이메일 발송 성공").doesNotContain(ADDRESS);
    }

    @Test
    @DisplayName("실패하면 예외를 던지고 메일 서버 문구에 섞인 주소도 기록과 예외에 남지 않는다")
    void failureKeepsErrorWithoutAddress() {
        // given
        refuseMail();

        // when
        Throwable thrown = catchThrowable(() -> service.send(ADDRESS, "예약 안내", "내용"));

        // then
        assertThat(thrown).isInstanceOf(RuntimeException.class).hasMessageContaining("이메일 발송 실패");
        assertThat(logs()).contains("이메일 발송 실패").contains("MailSendException").doesNotContain(ADDRESS);
        assertThat(printed(thrown)).doesNotContain(ADDRESS);
    }

    @Test
    @DisplayName("메일 서버가 받는 사람을 거절하면 오류 종류와 응답 번호는 남고 주소는 남지 않는다")
    void rejectedRecipientKeepsReasonOnly() {
        // given
        Exception rejected = new jakarta.mail.SendFailedException("Invalid Addresses",
                new jakarta.mail.MessagingException("550 5.1.1 <" + ADDRESS + "> No such user"));
        doThrow(new MailSendException(Map.of(new Object(), rejected))).when(mailSender).send(any(SimpleMailMessage.class));

        // when
        Throwable thrown = catchThrowable(() -> service.send(ADDRESS, "예약 안내", "내용"));

        // then
        assertThat(thrown).hasMessageContaining("SendFailedException").hasMessageContaining("550 5.1.1");
        assertThat(logs()).contains("SendFailedException").contains("550 5.1.1").doesNotContain(ADDRESS);
        assertThat(printed(thrown)).doesNotContain(ADDRESS);
    }

    @Test
    @DisplayName("양식 메일도 성공과 실패 모두 주소를 남기지 않고 어떤 양식인지는 남긴다")
    void templateLogHasNoAddress() {
        // given
        var template = mock(com.sleekydz86.core.notification.template.NotificationTemplate.class);
        when(templates.getTemplate("VISIT")).thenReturn(template);
        when(template.renderSubject(any())).thenReturn("안내");
        when(template.render(any())).thenReturn("내용");
        service.sendWithTemplate(ADDRESS, "VISIT", Map.of());
        refuseMail();

        // when
        Throwable thrown = catchThrowable(() -> service.sendWithTemplate(ADDRESS, "VISIT", Map.of()));

        // then
        assertThat(thrown).isInstanceOf(RuntimeException.class).hasMessageContaining("템플릿 기반 이메일 발송 실패");
        assertThat(logs()).contains("VISIT").doesNotContain(ADDRESS);
        assertThat(printed(thrown)).doesNotContain(ADDRESS);
    }
}
