package com.sleekydz86.support.survey.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.excel.imports.ExcelImportService;
import com.sleekydz86.core.security.masking.util.DataMaskingUtil;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.survey.dto.SurveyDtos.*;
import com.sleekydz86.support.survey.entity.*;
import com.sleekydz86.support.survey.repository.*;
import com.sleekydz86.support.survey.type.QuestionType;
import com.sleekydz86.support.survey.type.SurveyStatus;
import com.sleekydz86.support.survey.type.SurveyType;
import com.sleekydz86.support.survey.type.TargetStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SurveyService {

    public static final int MINIMUM_RESPONDENTS = 10;
    public static final int MAX_UPLOAD_ROWS = 1000;
    public static final long MAX_UPLOAD_BYTES = 1024L * 1024L;
    public static final String UPLOAD_HEADER = "번호";
    private static final int MAX_PAGE_SIZE = 100;

    private final SurveyRepository surveyRepository;
    private final SurveyQuestionRepository questionRepository;
    private final SurveyChoiceRepository choiceRepository;
    private final SurveyTargetRepository targetRepository;
    private final SurveyAnswerRepository answerRepository;
    private final SurveyLookupRepository lookupRepository;
    private final SurveyAccessService accessService;
    private final ExcelImportService excelImportService;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public Page<SurveyResponse> list(Long actorId, String type, String status, int page, int size) {
        String institution = accessService.requireManager(actorId);
        String typeName = isBlank(type) ? null : parse(SurveyType.class, type, "설문 유형").name();
        String statusName = isBlank(status) ? null : parse(SurveyStatus.class, status, "상태").name();
        Page<SurveyEntity> result = surveyRepository.search(institution, typeName, statusName, pageOf(page, size));
        Map<Long, Map<String, Long>> counts = new HashMap<>();
        if (!result.isEmpty()) {
            for (Object[] row : targetRepository.countByStatusIn(
                    result.getContent().stream().map(SurveyEntity::getSurveyId).toList(), institution)) {
                counts.computeIfAbsent(((Number) row[0]).longValue(), k -> new HashMap<>())
                        .put(String.valueOf(row[1]), ((Number) row[2]).longValue());
            }
        }
        return new PageImpl<>(result.getContent().stream()
                .map(survey -> toResponse(survey, counts.getOrDefault(survey.getSurveyId(), Map.of()))).toList(),
                result.getPageable(), result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public SurveyDetailResponse get(Long actorId, Long surveyId) {
        String institution = accessService.requireManager(actorId);
        SurveyEntity survey = owned(surveyId, institution);
        return new SurveyDetailResponse(toResponse(survey, institution), questions(surveyId, institution));
    }

    @Transactional
    public SurveyResponse create(Long actorId, SaveRequest request) {
        String institution = accessService.requireManager(actorId);
        SurveyType type = parse(SurveyType.class, request.surveyType(), "설문 유형");
        validate(request);
        LocalDateTime now = LocalDateTime.now();
        SurveyEntity saved = surveyRepository.save(SurveyEntity.builder()
                .inttCd(institution)
                .surveyType(type.name())
                .title(request.title().trim())
                .description(trimToNull(request.description()))
                .startDate(request.startDate())
                .endDate(request.endDate())
                .status(SurveyStatus.DRAFT.name())
                .createdBy(actorId)
                .createdAt(now)
                .updatedAt(now)
                .build());
        audit(actorId, "CREATE", "Survey", saved.getSurveyId(), "설문 등록 " + type.name());
        return toResponse(saved, institution);
    }

    @Transactional
    public SurveyResponse update(Long actorId, Long surveyId, SaveRequest request) {
        String institution = accessService.requireManager(actorId);
        validate(request);
        SurveyEntity survey = locked(surveyId, institution);
        survey.revise(request.title().trim(), trimToNull(request.description()),
                request.startDate(), request.endDate(), LocalDateTime.now());
        audit(actorId, "UPDATE", "Survey", surveyId, "설문 내용 수정");
        return toResponse(survey, institution);
    }

    @Transactional
    public SurveyDetailResponse replaceQuestions(Long actorId, Long surveyId, QuestionsRequest request) {
        String institution = accessService.requireManager(actorId);
        List<QuestionRequest> questions = request.questions();
        if (questions == null || questions.isEmpty() || questions.size() > 50) {
            throw new ValidationException("문항은 1개 이상 50개 이하로 입력해 주세요.");
        }
        questions.forEach(this::validateQuestion);
        SurveyEntity survey = locked(surveyId, institution);
        survey.requireStatus(SurveyStatus.DRAFT.name(), "작성 중인 설문만 문항을 바꿀 수 있습니다.");
        List<Long> oldIds = questionRepository.findBySurvey(surveyId, institution).stream()
                .map(SurveyQuestionEntity::getQuestionId).toList();
        if (!oldIds.isEmpty()) {
            choiceRepository.deleteByQuestions(oldIds, institution);
            questionRepository.deleteBySurvey(surveyId, institution);
        }
        int order = 1;
        for (QuestionRequest question : questions) {
            QuestionType type = parse(QuestionType.class, question.questionType(), "문항 종류");
            SurveyQuestionEntity saved = questionRepository.save(SurveyQuestionEntity.builder()
                    .surveyId(surveyId)
                    .inttCd(institution)
                    .sortNo(order++)
                    .questionType(type.name())
                    .content(question.content().trim())
                    .required(Boolean.TRUE.equals(question.required()))
                    .build());
            if (hasChoices(type)) {
                int choiceNo = 1;
                for (String content : question.choices()) {
                    choiceRepository.save(SurveyChoiceEntity.builder()
                            .questionId(saved.getQuestionId())
                            .inttCd(institution)
                            .sortNo(choiceNo++)
                            .content(content.trim())
                            .build());
                }
            }
        }
        audit(actorId, "UPDATE", "Survey", surveyId, "문항 " + questions.size() + "개 저장");
        return new SurveyDetailResponse(toResponse(survey, institution), questions(surveyId, institution));
    }

    @Transactional
    public SurveyResponse open(Long actorId, Long surveyId) {
        String institution = accessService.requireManager(actorId);
        SurveyEntity survey = locked(surveyId, institution);
        if (questionRepository.findBySurvey(surveyId, institution).isEmpty()) {
            throw new BusinessException("문항이 없는 설문은 진행할 수 없습니다.");
        }
        if (survey.getEndDate().isBefore(LocalDate.now())) {
            throw new BusinessException("종료일이 지난 설문은 진행할 수 없습니다.");
        }
        survey.open(LocalDateTime.now());
        audit(actorId, "UPDATE", "Survey", surveyId, "설문 진행 시작");
        return toResponse(survey, institution);
    }

    @Transactional
    public SurveyResponse close(Long actorId, Long surveyId) {
        String institution = accessService.requireManager(actorId);
        SurveyEntity survey = locked(surveyId, institution);
        survey.close(LocalDateTime.now());
        audit(actorId, "UPDATE", "Survey", surveyId, "설문 종료");
        return toResponse(survey, institution);
    }

    @Transactional
    public Page<TargetResponse> targets(Long actorId, Long surveyId, String status, int page, int size) {
        String institution = accessService.requireManager(actorId);
        SurveyEntity survey = owned(surveyId, institution);
        String statusName = isBlank(status) ? null : parse(TargetStatus.class, status, "대상 상태").name();
        Page<SurveyTargetEntity> result = targetRepository.search(surveyId, institution, statusName, pageOf(page, size));
        boolean patient = SurveyType.PATIENT.name().equals(survey.getSurveyType());
        Map<Long, String> names = displayNames(survey.getSurveyType(),
                result.getContent().stream().map(SurveyTargetEntity::getTargetRef).toList(), institution);
        Map<Long, String> assignees = userNames(result.getContent().stream()
                .map(SurveyTargetEntity::getAssigneeUserId).filter(java.util.Objects::nonNull).toList());
        List<TargetResponse> content = result.getContent().stream().map(t -> new TargetResponse(
                t.getTargetId(), t.getTargetRef(), names.getOrDefault(t.getTargetRef(), "-"), t.getStatus(),
                t.getAssigneeUserId(),
                t.getAssigneeUserId() == null ? null : assignees.getOrDefault(t.getAssigneeUserId(), "-"),
                patient ? t.getAnsweredAt() : null)).toList();
        audit(actorId, "READ", "SurveyTarget", surveyId, "대상자 조회 " + content.size() + "건");
        return new PageImpl<>(content, result.getPageable(), result.getTotalElements());
    }

    @Transactional
    public TargetAddResponse addTargets(Long actorId, Long surveyId, TargetsRequest request) {
        accessService.requireManager(actorId);
        List<Long> refs = request.targetRefs();
        if (refs == null || refs.isEmpty() || refs.size() > MAX_UPLOAD_ROWS) {
            throw new ValidationException("대상은 1건 이상 " + MAX_UPLOAD_ROWS + "건 이하로 입력해 주세요.");
        }
        return register(actorId, surveyId, refs, new ArrayList<>());
    }

    @Transactional
    public TargetAddResponse upload(Long actorId, Long surveyId, MultipartFile file) {
        accessService.requireManager(actorId);
        if (file == null || file.isEmpty()) {
            throw new ValidationException("업로드할 파일을 선택해 주세요.");
        }
        String name = file.getOriginalFilename();
        if (name == null || !name.endsWith(".xlsx")) {
            throw new ValidationException("xlsx 파일만 올릴 수 있습니다.");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new ValidationException("파일 크기는 1MB 이하여야 합니다.");
        }
        List<Map<String, Object>> rows;
        try {
            rows = excelImportService.parseExcel(file);
        } catch (IOException | RuntimeException e) {
            throw new ValidationException("엑셀 파일을 읽을 수 없습니다.");
        }
        if (rows.isEmpty() || !rows.get(0).containsKey(UPLOAD_HEADER)) {
            throw new ValidationException("첫 줄에 번호 제목이 있고 그 아래 대상 번호가 있어야 합니다.");
        }
        if (rows.size() > MAX_UPLOAD_ROWS) {
            throw new ValidationException("한 번에 " + MAX_UPLOAD_ROWS + "행까지 올릴 수 있습니다.");
        }
        List<Long> refs = new ArrayList<>();
        List<RejectedTarget> rejected = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Long ref = toRef(rows.get(i).get(UPLOAD_HEADER));
            if (ref == null) {
                rejected.add(new RejectedTarget("자료 " + (i + 1) + "번째 행", "번호 형식이 아닙니다."));
            } else {
                refs.add(ref);
            }
        }
        return register(actorId, surveyId, refs, rejected);
    }

    @Transactional
    public void removeTarget(Long actorId, Long surveyId, Long targetId) {
        String institution = accessService.requireManager(actorId);
        SurveyEntity survey = locked(surveyId, institution);
        survey.requireStatus(SurveyStatus.DRAFT.name(), "작성 중인 설문의 대상만 뺄 수 있습니다.");
        SurveyTargetEntity target = targetRepository.findOwned(targetId, institution)
                .filter(t -> t.getSurveyId().equals(surveyId))
                .orElseThrow(() -> new NotFoundException("설문 대상을 찾을 수 없습니다."));
        targetRepository.delete(target);
        audit(actorId, "DELETE", "SurveyTarget", targetId, "대상 제외");
    }

    @Transactional
    public AssignResponse assign(Long actorId, Long surveyId, AssignRequest request) {
        String institution = accessService.requireManager(actorId);
        List<Long> targetIds = request.targetIds();
        if (targetIds == null || targetIds.isEmpty() || targetIds.size() > MAX_UPLOAD_ROWS) {
            throw new ValidationException("배정할 대상을 선택해 주세요.");
        }
        SurveyEntity survey = locked(surveyId, institution);
        if (!SurveyType.PATIENT.name().equals(survey.getSurveyType())) {
            throw new BusinessException("직원 설문은 본인이 응답하므로 배정하지 않습니다.");
        }
        if (SurveyStatus.CLOSED.name().equals(survey.getStatus())) {
            throw new BusinessException("종료한 설문은 배정할 수 없습니다.");
        }
        if (request.assigneeUserId() == null || staffIds(List.of(request.assigneeUserId()), institution).isEmpty()) {
            throw new ValidationException("현재 기관의 사용 중인 직원을 선택해 주세요.");
        }
        Set<Long> requested = new LinkedHashSet<>(targetIds);
        int assigned = targetRepository.assignPending(surveyId, requested, institution, request.assigneeUserId());
        int skipped = requested.size() - assigned;
        audit(actorId, "UPDATE", "SurveyTarget", surveyId,
                "담당자 " + request.assigneeUserId() + " 배정 " + assigned + "건");
        return new AssignResponse(assigned, skipped);
    }

    @Transactional
    public Page<MyTargetResponse> myTargets(Long actorId, int page, int size) {
        String institution = TenantContext.requireTenantId();
        Page<SurveyTargetEntity> pending = targetRepository.findPendingFor(actorId, institution, LocalDate.now(),
                pageOf(page, size));
        Map<Long, SurveyEntity> surveys = new HashMap<>();
        if (!pending.isEmpty()) {
            surveyRepository.findAllOwned(pending.getContent().stream().map(SurveyTargetEntity::getSurveyId)
                    .distinct().toList(), institution).forEach(s -> surveys.put(s.getSurveyId(), s));
        }
        Map<Long, String> patients = displayNames(SurveyType.PATIENT.name(), refsOf(pending.getContent(), surveys,
                SurveyType.PATIENT), institution);
        Map<Long, String> staff = userNames(refsOf(pending.getContent(), surveys, SurveyType.STAFF));
        List<MyTargetResponse> content = pending.getContent().stream().map(target -> {
            SurveyEntity survey = surveys.get(target.getSurveyId());
            Map<Long, String> names = SurveyType.PATIENT.name().equals(survey.getSurveyType()) ? patients : staff;
            return new MyTargetResponse(target.getTargetId(), survey.getSurveyId(), survey.getSurveyType(),
                    survey.getTitle(), survey.getEndDate(), names.getOrDefault(target.getTargetRef(), "-"));
        }).toList();
        audit(actorId, "READ", "SurveyTarget", actorId, "내 설문 조회 " + content.size() + "건");
        return new PageImpl<>(content, pending.getPageable(), pending.getTotalElements());
    }

    private static List<Long> refsOf(List<SurveyTargetEntity> targets, Map<Long, SurveyEntity> surveys, SurveyType type) {
        return targets.stream()
                .filter(t -> type.name().equals(surveys.get(t.getSurveyId()).getSurveyType()))
                .map(SurveyTargetEntity::getTargetRef).toList();
    }

    @Transactional(readOnly = true)
    public SurveyDetailResponse answerForm(Long actorId, Long targetId) {
        String institution = TenantContext.requireTenantId();
        SurveyTargetEntity target = ownedTarget(targetId, institution);
        SurveyEntity survey = owned(target.getSurveyId(), institution);
        requireRespondent(actorId, survey, target);
        if (!survey.acceptsAnswerOn(LocalDate.now()) || !TargetStatus.PENDING.name().equals(target.getStatus())) {
            throw new BusinessException("응답할 수 있는 설문이 아닙니다.");
        }
        return new SurveyDetailResponse(toResponse(survey, institution), questions(survey.getSurveyId(), institution));
    }

    @Transactional
    public void answer(Long actorId, Long targetId, AnswerRequest request) {
        String institution = TenantContext.requireTenantId();
        SurveyTargetEntity target = ownedTarget(targetId, institution);
        SurveyEntity survey = surveyForAnswer(actorId, target, institution);
        List<SurveyAnswerEntity> answers = buildAnswers(target, questions(survey.getSurveyId(), institution), request, institution);
        finish(actorId, survey, targetId, institution, TargetStatus.ANSWERED);
        answerRepository.saveAll(answers);
        audit(actorId, "CREATE", "SurveyAnswer", targetId, "응답 완료");
    }

    @Transactional
    public void refuse(Long actorId, Long targetId) {
        String institution = TenantContext.requireTenantId();
        SurveyTargetEntity target = ownedTarget(targetId, institution);
        SurveyEntity survey = surveyForAnswer(actorId, target, institution);
        finish(actorId, survey, targetId, institution, TargetStatus.REFUSED);
        audit(actorId, "UPDATE", "SurveyTarget", targetId, "응답 거부 기록");
    }

    @Transactional
    public ResultResponse results(Long actorId, Long surveyId) {
        String institution = accessService.requireManager(actorId);
        owned(surveyId, institution).requireStatus(SurveyStatus.CLOSED.name(), "종료한 설문만 결과를 볼 수 있습니다.");
        Map<String, Long> counts = counts(surveyId, institution);
        long answered = counts.getOrDefault(TargetStatus.ANSWERED.name(), 0L);
        long refused = counts.getOrDefault(TargetStatus.REFUSED.name(), 0L);
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        boolean masked = answered < MINIMUM_RESPONDENTS;
        List<QuestionResult> results = masked ? List.of() : questionResults(surveyId, institution);
        audit(actorId, "READ", "Survey", surveyId, "설문 결과 조회");
        return new ResultResponse(total, answered, refused, MINIMUM_RESPONDENTS, masked, results);
    }

    private List<QuestionResult> questionResults(Long surveyId, String institution) {
        Map<Long, Long> respondents = new HashMap<>();
        for (Object[] row : answerRepository.countRespondents(surveyId, institution)) {
            respondents.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        Map<Long, Map<Integer, Long>> byChoice = new HashMap<>();
        Map<Long, Map<Integer, Long>> byScale = new HashMap<>();
        for (Object[] row : answerRepository.aggregate(surveyId, institution)) {
            Long questionId = ((Number) row[0]).longValue();
            long count = ((Number) row[3]).longValue();
            byChoice.computeIfAbsent(questionId, k -> new HashMap<>())
                    .merge(((Number) row[1]).intValue(), count, Long::sum);
            if (row[2] != null) {
                byScale.computeIfAbsent(questionId, k -> new HashMap<>())
                        .merge(((Number) row[2]).intValue(), count, Long::sum);
            }
        }
        return questions(surveyId, institution).stream().map(question -> {
            long count = respondents.getOrDefault(question.questionId(), 0L);
            if (count < MINIMUM_RESPONDENTS) {
                return new QuestionResult(question.questionId(), question.questionType(), question.content(),
                        true, count, null, List.of());
            }
            QuestionType type = QuestionType.valueOf(question.questionType());
            List<ChoiceResult> distribution = new ArrayList<>();
            Double average = null;
            if (hasChoices(type)) {
                Map<Integer, Long> found = byChoice.getOrDefault(question.questionId(), Map.of());
                question.choices().forEach(c -> distribution.add(
                        new ChoiceResult(c.choiceNo(), c.content(), found.getOrDefault(c.choiceNo(), 0L))));
            } else if (type == QuestionType.SCALE5) {
                Map<Integer, Long> found = byScale.getOrDefault(question.questionId(), Map.of());
                long sum = 0;
                for (int score = 1; score <= 5; score++) {
                    long scored = found.getOrDefault(score, 0L);
                    distribution.add(new ChoiceResult(score, score + "점", scored));
                    sum += scored * score;
                }
                average = Math.round(sum * 100.0 / count) / 100.0;
            }
            return new QuestionResult(question.questionId(), question.questionType(), question.content(),
                    false, count, average, distribution);
        }).toList();
    }

    private TargetAddResponse register(Long actorId, Long surveyId, List<Long> refs, List<RejectedTarget> rejected) {
        String institution = accessService.requireManager(actorId);
        SurveyEntity survey = locked(surveyId, institution);
        if (SurveyStatus.CLOSED.name().equals(survey.getStatus())) {
            throw new BusinessException("종료한 설문에는 대상을 추가할 수 없습니다.");
        }
        Set<Long> existing = new HashSet<>(targetRepository.findRefs(surveyId, institution));
        boolean patient = SurveyType.PATIENT.name().equals(survey.getSurveyType());
        int added = 0;
        int duplicated = 0;
        List<Long> candidates = refs.stream().filter(ref -> ref != null && ref > 0 && !existing.contains(ref)).distinct().toList();
        Set<Long> knownRefs = new HashSet<>();
        if (!candidates.isEmpty()) {
            if (patient) {
                knownRefs.addAll(displayNames(SurveyType.PATIENT.name(), candidates, institution).keySet());
            } else {
                knownRefs.addAll(staffIds(candidates, institution));
            }
        }
        LocalDateTime now = LocalDateTime.now();
        for (Long ref : refs) {
            if (ref == null || ref <= 0) {
                rejected.add(new RejectedTarget(String.valueOf(ref), "번호 형식이 아닙니다."));
                continue;
            }
            if (existing.contains(ref)) {
                duplicated++;
                continue;
            }
            if (!knownRefs.contains(ref)) {
                rejected.add(new RejectedTarget(String.valueOf(ref), "현재 기관에서 대상을 찾을 수 없습니다."));
                continue;
            }
            targetRepository.save(SurveyTargetEntity.builder()
                    .surveyId(surveyId)
                    .inttCd(institution)
                    .targetRef(ref)
                    .status(TargetStatus.PENDING.name())
                    .createdAt(now)
                    .build());
            existing.add(ref);
            added++;
        }
        audit(actorId, "CREATE", "SurveyTarget", surveyId,
                "대상 추가 " + added + "건 중복 " + duplicated + "건 거부 " + rejected.size() + "건");
        return new TargetAddResponse(added, duplicated, rejected);
    }

    private List<SurveyAnswerEntity> buildAnswers(SurveyTargetEntity target, List<QuestionResponse> questions,
                                                  AnswerRequest request, String institution) {
        Map<Long, AnswerItem> items = new HashMap<>();
        for (AnswerItem item : request.answers() == null ? List.<AnswerItem>of() : request.answers()) {
            if (item == null || item.questionId() == null || items.put(item.questionId(), item) != null) {
                throw new ValidationException("문항별 응답은 한 번씩만 보내 주세요.");
            }
        }
        Set<Long> known = new HashSet<>();
        List<SurveyAnswerEntity> answers = new ArrayList<>();
        for (QuestionResponse question : questions) {
            known.add(question.questionId());
            AnswerItem item = items.get(question.questionId());
            int before = answers.size();
            if (item != null) {
                addAnswer(answers, target, question, item, institution);
            }
            if (question.required() && answers.size() == before) {
                throw new ValidationException(question.sortNo() + "번 문항은 필수입니다.");
            }
        }
        if (!known.containsAll(items.keySet())) {
            throw new ValidationException("이 설문에 없는 문항이 있습니다.");
        }
        if (answers.isEmpty()) {
            throw new ValidationException("응답을 한 개 이상 입력해 주세요.");
        }
        return answers;
    }

    private void addAnswer(List<SurveyAnswerEntity> answers, SurveyTargetEntity target, QuestionResponse question,
                           AnswerItem item, String institution) {
        QuestionType type = QuestionType.valueOf(question.questionType());
        if (hasChoices(type)) {
            if (item.choices() == null || item.choices().isEmpty()) {
                return;
            }
            Set<Integer> chosen = new LinkedHashSet<>(item.choices());
            boolean valid = chosen.stream().allMatch(no -> question.choices().stream().anyMatch(c -> Integer.valueOf(c.choiceNo()).equals(no)));
            if (!valid || (type == QuestionType.SINGLE && chosen.size() != 1)) {
                throw new ValidationException(question.sortNo() + "번 문항의 선택이 올바르지 않습니다.");
            }
            chosen.forEach(no -> answers.add(answer(target, question, institution, no, null, null)));
        } else if (type == QuestionType.SCALE5) {
            if (item.scale() == null) {
                return;
            }
            if (item.scale() < 1 || item.scale() > 5) {
                throw new ValidationException(question.sortNo() + "번 문항은 1점부터 5점까지입니다.");
            }
            answers.add(answer(target, question, institution, 0, item.scale(), null));
        } else {
            if (isBlank(item.text())) {
                return;
            }
            int limit = type == QuestionType.SHORT ? 200 : 2000;
            if (item.text().trim().length() > limit) {
                throw new ValidationException(question.sortNo() + "번 문항은 " + limit + "자 이하입니다.");
            }
            answers.add(answer(target, question, institution, 0, null, item.text().trim()));
        }
    }

    private SurveyAnswerEntity answer(SurveyTargetEntity target, QuestionResponse question, String institution,
                                      int choiceNo, Integer scale, String text) {
        return SurveyAnswerEntity.builder()
                .targetId(target.getTargetId())
                .surveyId(target.getSurveyId())
                .questionId(question.questionId())
                .inttCd(institution)
                .choiceNo(choiceNo)
                .scaleValue(scale)
                .textValue(text)
                .build();
    }

    private SurveyEntity surveyForAnswer(Long actorId, SurveyTargetEntity target, String institution) {
        SurveyEntity survey = surveyRepository.lockForAnswer(target.getSurveyId(), institution)
                .orElseThrow(() -> new NotFoundException("설문을 찾을 수 없습니다."));
        requireRespondent(actorId, survey, target);
        if (!survey.acceptsAnswerOn(LocalDate.now())) {
            throw new BusinessException("응답할 수 있는 기간이 아닙니다.");
        }
        return survey;
    }

    private void finish(Long actorId, SurveyEntity survey, Long targetId, String institution, TargetStatus status) {
        Long assignee = SurveyType.PATIENT.name().equals(survey.getSurveyType()) ? actorId : null;
        if (targetRepository.finish(targetId, institution, status.name(), LocalDateTime.now(), assignee) != 1) {
            throw new DuplicateException("이미 처리했거나 담당자가 바뀐 설문 대상입니다.");
        }
    }

    private void requireRespondent(Long actorId, SurveyEntity survey, SurveyTargetEntity target) {
        boolean allowed = SurveyType.PATIENT.name().equals(survey.getSurveyType())
                ? actorId.equals(target.getAssigneeUserId())
                : actorId.equals(target.getTargetRef());
        if (!allowed) {
            throw new ForbiddenException("이 설문에 응답할 권한이 없습니다.");
        }
    }

    private SurveyEntity owned(Long surveyId, String institution) {
        return surveyRepository.findOwned(surveyId, institution)
                .orElseThrow(() -> new NotFoundException("설문을 찾을 수 없습니다."));
    }

    private SurveyEntity locked(Long surveyId, String institution) {
        return surveyRepository.lockOwned(surveyId, institution)
                .orElseThrow(() -> new NotFoundException("설문을 찾을 수 없습니다."));
    }

    private SurveyTargetEntity ownedTarget(Long targetId, String institution) {
        return targetRepository.findOwned(targetId, institution)
                .orElseThrow(() -> new NotFoundException("설문 대상을 찾을 수 없습니다."));
    }

    private List<Long> staffIds(List<Long> ids, String institution) {
        return lookupRepository.staffIds(ids, institution, AccountStatus.ACTIVE, List.of(RoleType.ADMIN, RoleType.WAIT));
    }

    private Map<Long, String> displayNames(String surveyType, List<Long> refs, String institution) {
        if (!SurveyType.PATIENT.name().equals(surveyType)) {
            return userNames(refs);
        }
        Map<Long, String> names = new HashMap<>();
        if (!refs.isEmpty()) {
            for (Object[] row : lookupRepository.patientNames(refs, institution)) {
                names.put(((Number) row[0]).longValue(), DataMaskingUtil.maskName((String) row[1]));
            }
        }
        return names;
    }

    private Map<Long, String> userNames(List<Long> ids) {
        Map<Long, String> names = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Object[] row : lookupRepository.userNames(ids)) {
                names.put(((Number) row[0]).longValue(), (String) row[1]);
            }
        }
        return names;
    }

    private Map<String, Long> counts(Long surveyId, String institution) {
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : targetRepository.countByStatus(surveyId, institution)) {
            counts.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
        }
        return counts;
    }

    private SurveyResponse toResponse(SurveyEntity survey, String institution) {
        return toResponse(survey, counts(survey.getSurveyId(), institution));
    }

    private SurveyResponse toResponse(SurveyEntity survey, Map<String, Long> counts) {
        return new SurveyResponse(survey.getSurveyId(), survey.getSurveyType(), survey.getTitle(),
                survey.getDescription(), survey.getStartDate(), survey.getEndDate(), survey.getStatus(),
                counts.values().stream().mapToLong(Long::longValue).sum(),
                counts.getOrDefault(TargetStatus.ANSWERED.name(), 0L));
    }

    private List<QuestionResponse> questions(Long surveyId, String institution) {
        List<SurveyQuestionEntity> questions = questionRepository.findBySurvey(surveyId, institution);
        if (questions.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ChoiceResponse>> choices = new HashMap<>();
        for (SurveyChoiceEntity choice : choiceRepository.findByQuestions(
                questions.stream().map(SurveyQuestionEntity::getQuestionId).toList(), institution)) {
            choices.computeIfAbsent(choice.getQuestionId(), k -> new ArrayList<>())
                    .add(new ChoiceResponse(choice.getSortNo(), choice.getContent()));
        }
        return questions.stream().map(q -> new QuestionResponse(q.getQuestionId(), q.getSortNo(), q.getQuestionType(),
                q.getContent(), q.getRequired(), choices.getOrDefault(q.getQuestionId(), List.of()))).toList();
    }

    private void validate(SaveRequest request) {
        if (isBlank(request.title()) || request.title().trim().length() > 200) {
            throw new ValidationException("제목은 1자 이상 200자 이하로 입력해 주세요.");
        }
        if (request.description() != null && request.description().trim().length() > 1000) {
            throw new ValidationException("설명은 1000자 이하로 입력해 주세요.");
        }
        if (request.startDate() == null || request.endDate() == null || request.endDate().isBefore(request.startDate())) {
            throw new ValidationException("설문 기간을 올바르게 입력해 주세요.");
        }
    }

    private void validateQuestion(QuestionRequest question) {
        if (question == null || isBlank(question.content()) || question.content().trim().length() > 500) {
            throw new ValidationException("문항 내용은 1자 이상 500자 이하로 입력해 주세요.");
        }
        QuestionType type = parse(QuestionType.class, question.questionType(), "문항 종류");
        List<String> choices = question.choices() == null ? List.of() : question.choices();
        if (!hasChoices(type)) {
            if (!choices.isEmpty()) {
                throw new ValidationException("선택지는 객관식 문항에만 넣을 수 있습니다.");
            }
            return;
        }
        boolean invalid = choices.size() < 2 || choices.size() > 10
                || choices.stream().anyMatch(c -> isBlank(c) || c.trim().length() > 200)
                || choices.stream().map(c -> c.trim()).distinct().count() != choices.size();
        if (invalid) {
            throw new ValidationException("선택지는 서로 다른 내용으로 2개 이상 10개 이하로 입력해 주세요.");
        }
    }

    private void audit(Long actorId, String action, String entityType, Long entityId, String detail) {
        auditService.logAuditRequired(actorId, action, entityType, String.valueOf(entityId), null, detail, null, null);
    }

    private static Long toRef(Object value) {
        if (value == null) {
            return null;
        }
        try {
            long ref = new BigDecimal(value.toString().trim()).longValueExact();
            return ref > 0 ? ref : null;
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }

    private static boolean hasChoices(QuestionType type) {
        return type == QuestionType.SINGLE || type == QuestionType.MULTI;
    }

    private static PageRequest pageOf(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String trimToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, String label) {
        try {
            return Enum.valueOf(type, value == null ? "" : value.trim());
        } catch (IllegalArgumentException e) {
            throw new ValidationException(label + " 값이 올바르지 않습니다.");
        }
    }
}
