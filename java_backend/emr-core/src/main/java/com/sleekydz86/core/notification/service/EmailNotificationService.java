package com.sleekydz86.core.notification.service;

import com.sleekydz86.core.notification.template.NotificationTemplate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmailNotificationService implements NotificationService {

    private final JavaMailSender mailSender;
    private final NotificationTemplateService templateService;

    @Override
    public void send(String recipient, String subject, String message) {
        try {
            SimpleMailMessage mailMessage = new SimpleMailMessage();
            mailMessage.setTo(recipient);
            mailMessage.setSubject(subject);
            mailMessage.setText(message);
            mailSender.send(mailMessage);
            log.info("이메일 발송 성공");
        } catch (Exception e) {
            EmailDeliveryException failure = new EmailDeliveryException("이메일 발송 실패", e);
            log.error("이메일을 보내지 못했습니다", failure);
            throw failure;
        }
    }

    @Override
    public void sendWithTemplate(String recipient, String templateId, Map<String, Object> variables) {
        try {

            NotificationTemplate template = templateService.getTemplate(templateId);

            String renderedSubject = template.renderSubject(variables);
            String renderedBody = template.render(variables);

            send(recipient, renderedSubject, renderedBody);
            log.info("템플릿 기반 이메일 발송 성공: 템플릿={}", templateId);
        } catch (Exception e) {
            EmailDeliveryException failure = new EmailDeliveryException("템플릿 기반 이메일 발송 실패", e);
            log.error("템플릿 기반 이메일을 보내지 못했습니다: 템플릿={}", templateId, failure);
            throw failure;
        }
    }
}

