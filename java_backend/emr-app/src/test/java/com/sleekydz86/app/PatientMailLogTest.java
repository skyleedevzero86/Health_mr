package com.sleekydz86.app;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.notification.service.EmailNotificationService;
import com.sleekydz86.core.notification.service.NotificationTemplateService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.notification.PrescriptionNotificationService;
import com.sleekydz86.finance.medicalfee.entity.MedicalFeeEntity;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeNotificationMessageBuilder;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeNotificationService;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.service.PaymentNotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("환자에게 보내는 알림 네 가지의 실제 기록 파일에 이메일이 없다")
class PatientMailLogTest {

    private static final String ADDRESS = "hana.kim@example.com";
    private static final Pattern ANY_EMAIL = Pattern.compile("[\\w.%+-]+@[\\w-]+\\.[A-Za-z]{2,}");

    private final LoggingSystem loggingSystem = LoggingSystem.get(getClass().getClassLoader());
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final EmailNotificationService mail =
            new EmailNotificationService(mailSender, mock(NotificationTemplateService.class));

    @TempDir
    private Path folder;
    private OutputStreamAppender<ILoggingEvent> console;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void useApplicationLogSettings() {
        loggingSystem.beforeInitialize();
        loggingSystem.initialize(new LoggingInitializationContext(new MockEnvironment()), "classpath:logback-spring.xml", null);
        Logger root = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        console = (OutputStreamAppender<ILoggingEvent>) root.getAppender("CONSOLE");
        events.start();
        root.addAppender(events);
    }

    @AfterEach
    void reset() {
        loggingSystem.cleanUp();
    }

    @Test
    @DisplayName("메일이 나가면 네 가지 모두 완료 기록이 남고 이메일은 0건이다")
    void deliveredMailLeavesNoAddress() throws IOException {
        // given
        String[] finished = {"처방 생성 알림 발송 완료", "진료비 등록 알림 발송 성공", "결제 완료 알림 발송 성공", "미납 알림 발송 성공"};

        // when
        sendAll();

        // then
        verify(mailSender, times(4)).send(any(SimpleMailMessage.class));
        assertThat(rawRecords()).contains(finished).doesNotContainPattern(ANY_EMAIL);
        assertThat(recordFile()).contains(finished).doesNotContainPattern(ANY_EMAIL);
    }

    @Test
    @DisplayName("메일 서버가 주소를 담아 거절해도 네 가지 모두 실패 기록이 남고 이메일은 0건이다")
    void refusedMailLeavesNoAddress() throws IOException {
        // given
        String[] failed = {"처방 생성 알림 발송 실패", "진료비 등록 알림 발송 실패", "결제 완료 알림 발송 실패", "미납 알림 발송 실패"};
        doThrow(new MailSendException("보내지 못함", new IllegalStateException("550 No such user " + ADDRESS)))
                .when(mailSender).send(any(SimpleMailMessage.class));

        // when
        sendAll();

        // then
        assertThat(rawRecords()).contains(failed).contains("MailSendException").doesNotContainPattern(ANY_EMAIL);
        assertThat(recordFile()).contains(failed).contains("MailSendException").doesNotContainPattern(ANY_EMAIL);
    }

    private void sendAll() {
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientEmailValue()).thenReturn(ADDRESS);
        when(patient.getPatientName()).thenReturn("김하나");
        PrescriptionEntity prescription = mock(PrescriptionEntity.class, RETURNS_DEEP_STUBS);
        when(prescription.getPatientEntity()).thenReturn(patient);
        MedicalFeeEntity fee = mock(MedicalFeeEntity.class, RETURNS_DEEP_STUBS);
        when(fee.getTreatmentEntity().getCheckInEntity().getPatientEntity()).thenReturn(patient);
        PaymentEntity payment = mock(PaymentEntity.class);
        when(payment.getPatientEntity()).thenReturn(patient);

        PrescriptionNotificationService prescriptions = new PrescriptionNotificationService(mail);
        ReflectionTestUtils.setField(prescriptions, "notificationEnabled", true);
        ReflectionTestUtils.setField(prescriptions, "notifyOnCreate", true);
        prescriptions.sendPrescriptionCreatedNotification(prescription);
        new MedicalFeeNotificationService(mail, new MedicalFeeNotificationMessageBuilder())
                .sendMedicalFeeRegisteredNotification(fee);
        PaymentNotificationService payments = new PaymentNotificationService(mail);
        payments.sendPaymentCompletedNotification(payment);
        payments.sendUnpaidNotification(payment);
    }

    private String rawRecords() {
        StringBuilder text = new StringBuilder();
        for (ILoggingEvent event : events.list) {
            text.append(event.getFormattedMessage()).append('\n');
            if (event.getThrowableProxy() != null) {
                text.append(ThrowableProxyUtil.asString(event.getThrowableProxy())).append('\n');
            }
        }
        return text.toString();
    }

    private String recordFile() throws IOException {
        Path file = folder.resolve("app.log");
        try (OutputStream out = Files.newOutputStream(file)) {
            for (ILoggingEvent event : events.list) {
                out.write(console.getEncoder().encode(event));
            }
        }
        return Files.readString(file);
    }
}
