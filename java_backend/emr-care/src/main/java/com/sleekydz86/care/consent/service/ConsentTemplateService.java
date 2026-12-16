package com.sleekydz86.care.consent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sleekydz86.care.consent.dto.CheckDef;
import com.sleekydz86.care.consent.dto.SectionDef;
import com.sleekydz86.care.consent.dto.TemplateRequest;
import com.sleekydz86.care.consent.dto.TemplateResponse;
import com.sleekydz86.care.consent.entity.ConsentTemplateEntity;
import com.sleekydz86.care.consent.entity.ConsentTemplateStatus;
import com.sleekydz86.care.consent.repository.ConsentTemplateRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ConsentTemplateService {

    static final List<String> DEFAULT_RESOURCES = List.of(
            "consent/templates/surgery.json",
            "consent/templates/anesthesia.json",
            "consent/templates/blood.json");

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,39}");
    private static final Pattern KEY = Pattern.compile("[a-zA-Z][a-zA-Z0-9]{0,29}");
    private static final int MAX_ITEMS = 20;
    private static final TypeReference<List<SectionDef>> SECTIONS = new TypeReference<>() {
    };
    private static final TypeReference<List<CheckDef>> CHECKS = new TypeReference<>() {
    };

    private final ConsentTemplateRepository templateRepository;
    private final AuditService auditService;

    @Transactional
    public TemplateResponse create(Long userId, TemplateRequest request) {
        validate(request, true);
        if (templateRepository.findFirstByTemplateCodeOrderByVersionNoDesc(request.code()).isPresent()) {
            throw new ValidationException("이미 있는 양식 코드입니다. 고치려면 개정을 사용하세요.");
        }
        TemplateResponse created = save(ConsentTemplateEntity.draft(request.code(), 1, request.title(), request.bodyText(),
                ConsentJson.write(request.sections()), ConsentJson.write(request.checks()), userId));
        audit(userId, "CONSENT_TEMPLATE_CREATE", created.templateId(), request.code());
        return created;
    }

    @Transactional
    public TemplateResponse update(Long userId, Long templateId, TemplateRequest request) {
        validate(request, false);
        find(templateId);
        int updated = templateRepository.updateIfDraft(templateId, request.title(), request.bodyText(),
                ConsentJson.write(request.sections()), ConsentJson.write(request.checks()));
        if (updated == 0) {
            throw new BusinessException("초안만 고칠 수 있습니다. 배포한 양식은 개정으로 새 버전을 만드세요.");
        }
        audit(userId, "CONSENT_TEMPLATE_UPDATE", templateId, null);
        return toResponse(find(templateId));
    }

    @Transactional
    public TemplateResponse publish(Long userId, Long templateId) {
        find(templateId);
        if (templateRepository.publishIfDraft(templateId, LocalDateTime.now()) == 0) {
            throw new BusinessException("초안만 배포할 수 있습니다.");
        }
        audit(userId, "CONSENT_TEMPLATE_PUBLISH", templateId, null);
        return toResponse(find(templateId));
    }

    @Transactional
    public TemplateResponse retire(Long userId, Long templateId) {
        find(templateId);
        if (templateRepository.retireIfPublished(templateId, LocalDateTime.now()) == 0) {
            throw new BusinessException("배포한 양식만 폐기할 수 있습니다.");
        }
        audit(userId, "CONSENT_TEMPLATE_RETIRE", templateId, null);
        return toResponse(find(templateId));
    }

    @Transactional
    public TemplateResponse revise(Long userId, Long templateId) {
        ConsentTemplateEntity source = find(templateId);
        if (templateRepository.existsByTemplateCodeAndStatus(source.getTemplateCode(), ConsentTemplateStatus.DRAFT)) {
            throw new BusinessException("이미 고치는 중인 초안이 있습니다.");
        }
        int latest = templateRepository.findFirstByTemplateCodeOrderByVersionNoDesc(source.getTemplateCode())
                .map(ConsentTemplateEntity::getVersionNo).orElse(source.getVersionNo());
        TemplateResponse revised = save(ConsentTemplateEntity.draft(source.getTemplateCode(), latest + 1,
                source.getTitle(), source.getBodyText(), source.getSectionsJson(), source.getChecksJson(), userId));
        audit(userId, "CONSENT_TEMPLATE_REVISE", revised.templateId(), source.getTemplateCode());
        return revised;
    }

    @Transactional
    public List<String> importDefaults(Long userId) {
        List<String> created = new ArrayList<>();
        for (String resource : DEFAULT_RESOURCES) {
            TemplateRequest request = loadDefault(resource);
            if (templateRepository.findFirstByTemplateCodeOrderByVersionNoDesc(request.code()).isEmpty()) {
                create(userId, request);
                created.add(request.code());
            }
        }
        return created;
    }

    @Transactional(readOnly = true)
    public TemplateResponse get(Long templateId) {
        return toResponse(find(templateId));
    }

    @Transactional(readOnly = true)
    public List<TemplateResponse> list(String code) {
        List<ConsentTemplateEntity> templates = code == null || code.isBlank()
                ? templateRepository.findAllByOrderByTemplateCodeAscVersionNoDesc()
                : templateRepository.findByTemplateCodeOrderByVersionNoDesc(code);
        return templates.stream().map(this::toResponse).toList();
    }

    public ConsentTemplateEntity find(Long templateId) {
        return templateRepository.findById(templateId)
                .orElseThrow(() -> new NotFoundException("동의서 양식을 찾을 수 없습니다."));
    }

    public TemplateResponse toResponse(ConsentTemplateEntity template) {
        return TemplateResponse.of(template, sections(template), checks(template));
    }

    public static List<SectionDef> sections(ConsentTemplateEntity template) {
        return ConsentJson.read(template.getSectionsJson(), SECTIONS);
    }

    public static List<CheckDef> checks(ConsentTemplateEntity template) {
        return ConsentJson.read(template.getChecksJson(), CHECKS);
    }

    private void audit(Long userId, String action, Long templateId, String detail) {
        auditService.logAuditRequired(userId, action, "CONSENT_TEMPLATE", String.valueOf(templateId), null, detail, null, null);
    }

    private TemplateResponse save(ConsentTemplateEntity template) {
        try {
            return toResponse(templateRepository.saveAndFlush(template));
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateException("같은 양식 버전이 이미 있습니다.");
        }
    }

    private TemplateRequest loadDefault(String resource) {
        try (InputStream in = new ClassPathResource(resource).getInputStream()) {
            return ConsentJson.mapper().readValue(in, TemplateRequest.class);
        } catch (IOException e) {
            throw new IllegalStateException("기본 양식을 읽지 못했습니다: " + resource, e);
        }
    }

    private static void validate(TemplateRequest request, boolean requireCode) {
        if (request == null) {
            throw new ValidationException("양식 내용이 비어 있습니다.");
        }
        if (requireCode && (request.code() == null || !CODE.matcher(request.code()).matches())) {
            throw new ValidationException("양식 코드는 영문 대문자와 숫자와 밑줄 2자에서 40자여야 합니다.");
        }
        if (request.title() == null || request.title().isBlank() || request.title().length() > 200) {
            throw new ValidationException("양식 제목은 1자에서 200자여야 합니다.");
        }
        if (request.bodyText() == null || request.bodyText().isBlank() || request.bodyText().length() > 5000) {
            throw new ValidationException("안내문은 1자에서 5000자여야 합니다.");
        }
        List<SectionDef> sections = request.sections();
        if (sections == null || sections.isEmpty() || sections.size() > MAX_ITEMS) {
            throw new ValidationException("설명 항목은 1개에서 " + MAX_ITEMS + "개여야 합니다.");
        }
        Set<String> keys = new HashSet<>();
        for (SectionDef section : sections) {
            if (section == null || section.key() == null || !KEY.matcher(section.key()).matches()
                    || section.label() == null || section.label().isBlank() || section.label().length() > 100
                    || !keys.add(section.key())) {
                throw new ValidationException("설명 항목의 키와 이름이 올바르지 않거나 겹칩니다.");
            }
        }
        List<CheckDef> checks = request.checks();
        if (checks == null || checks.size() > MAX_ITEMS) {
            throw new ValidationException("확인 항목은 " + MAX_ITEMS + "개 이하여야 합니다.");
        }
        Set<String> checkKeys = new HashSet<>();
        for (CheckDef check : checks) {
            if (check == null || check.key() == null || !KEY.matcher(check.key()).matches()
                    || check.text() == null || check.text().isBlank() || check.text().length() > 300
                    || !checkKeys.add(check.key())) {
                throw new ValidationException("확인 항목의 키와 문장이 올바르지 않거나 겹칩니다.");
            }
        }
    }
}
