package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.domain.user.type.RoleType;
import java.util.Comparator;
import com.sleekydz86.care.document.storage.DocumentObjectStorage;
import com.sleekydz86.care.signature.service.SigningImage;
import com.sleekydz86.care.signature.service.StaffSignatureService;
import com.sleekydz86.care.signeddocument.dto.SignedDocumentRequest;
import com.sleekydz86.care.signeddocument.dto.SignedDocumentResponse;
import com.sleekydz86.care.signeddocument.dto.SignedPreviewResponse;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentEntity;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentFileEntity;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentStatus;
import com.sleekydz86.care.signeddocument.repository.SignedDocumentFileRepository;
import com.sleekydz86.care.signeddocument.repository.SignedDocumentRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.PaperPdf;
import com.sleekydz86.core.file.document.print.DocumentPrintLog;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.ProfessionalLicenseQuery;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SignedDocumentService {

    static final String AUDIT_ENTITY = "SIGNED_DOCUMENT";
    private static final String UNSIGNED_MARK = "미서명 / 정식 발급 전";
    private static final String DRAFT_MARK = "정식 발급 전";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Logger log = LoggerFactory.getLogger(SignedDocumentService.class);

    private final Map<SignedDocumentKind, PaperSource> sources;
    private final SignedDocumentRepository documentRepository;
    private final SignedDocumentFileRepository fileRepository;
    private final StaffSignatureService signatureService;
    private final UserMembershipQuery membershipQuery;
    private final ProfessionalLicenseQuery licenseQuery;
    private final DocumentObjectStorage storage;
    private final DocumentExporter exporter;
    private final DocumentPrintLog printLog;
    private final AuditService auditService;
    private final SignedDocumentCancelService cancelService;
    private final EntityManager entityManager;
    private final TransactionTemplate transaction;

    private record Stored(DocumentFormat format, String objectKey, byte[] content, String sha256) {
    }

    public record FileContent(byte[] content, DocumentFormat format, String fileName) {
    }

    public SignedDocumentService(List<PaperSource> sources, SignedDocumentRepository documentRepository,
                                 SignedDocumentFileRepository fileRepository, StaffSignatureService signatureService,
                                 UserMembershipQuery membershipQuery, ProfessionalLicenseQuery licenseQuery,
                                 DocumentObjectStorage storage,
                                 DocumentExporter exporter, DocumentPrintLog printLog, AuditService auditService,
                                 SignedDocumentCancelService cancelService,
                                 EntityManager entityManager, PlatformTransactionManager transactionManager) {
        this.sources = sources.stream().collect(Collectors.toMap(PaperSource::kind, Function.identity()));
        this.documentRepository = documentRepository;
        this.fileRepository = fileRepository;
        this.signatureService = signatureService;
        this.membershipQuery = membershipQuery;
        this.licenseQuery = licenseQuery;
        this.storage = storage;
        this.exporter = exporter;
        this.printLog = printLog;
        this.auditService = auditService;
        this.cancelService = cancelService;
        this.entityManager = entityManager;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public SignedPreviewResponse preview(Long userId, SignedDocumentKind kind, Long sourceId) {
        requireIssuer(userId, kind);
        PaperDraft draft = transaction.execute(status -> ownDraft(userId, kind, sourceId));
        auditService.logRead(userId, AUDIT_ENTITY, kind + ":" + sourceId, null);
        Optional<SigningImage> signature = kind.signed() ? signatureService.findForSigning(userId) : Optional.empty();
        String hash = draft.sheet().contentSha256();
        List<String> problems = problems(kind, draft);
        if (kind.signed() && signature.isEmpty()) {
            problems.add("등록한 서명이 없습니다. 내정보 변경하기의 내 서명 관리에서 먼저 등록해 주세요.");
        }
        documentRepository.findByActiveSource(sourceKey(kind, sourceId))
                .filter(issued -> issued.getContentSha256().equals(hash))
                .ifPresent(issued -> problems.add("같은 내용으로 이미 발급한 문서가 있습니다."));
        try {
            byte[] pdf = PaperPdf.write(draft.sheet(), signature.map(SigningImage::png).orElse(null), "발급 전",
                    kind.signed() ? UNSIGNED_MARK : DRAFT_MARK);
            return new SignedPreviewResponse(hash, signature.map(SigningImage::signatureId).orElse(null), problems,
                    PaperPdf.pages(pdf, null));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public SignedDocumentResponse issue(Long userId, SignedDocumentRequest request) {
        requireIssuer(userId, request.kind());
        requireSignatureChoice(request);
        PaperDraft draft = transaction.execute(status -> ownDraft(userId, request.kind(), request.sourceId()));
        requireNoProblem(request.kind(), draft);
        requireSame(draft, request);
        SigningImage signature = !request.kind().signed() ? null : signatureService.findForSigning(userId)
                .filter(found -> found.signatureId().equals(request.signatureId()))
                .orElseThrow(() -> new DuplicateException("미리보기 뒤에 서명이 바뀌었습니다. 다시 확인해 주세요."));
        LocalDateTime signedAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        List<Stored> files = files(request, draft, signature, issuedText(userId, request.kind(), signedAt));
        try {
            files.forEach(this::store);
            return transaction.execute(status -> record(userId, request, signedAt, files));
        } catch (RuntimeException e) {
            recover(userId, request, files, e);
            throw e;
        }
    }

    public List<SignedDocumentResponse> list(Long userId, SignedDocumentKind kind, Long sourceId) {
        requireReader(userId, kind);
        return responses(documentRepository.findByInttCdAndDocumentKindAndSourceIdOrderByVersionNoDesc(
                TenantContext.requireTenantId(), kind, sourceId));
    }

    public List<byte[]> pages(Long userId, Long signedId) {
        SignedDocumentEntity document = readable(userId, signedId);
        byte[] pdf = verified(file(document, DocumentFormat.PDF));
        auditService.logRead(userId, AUDIT_ENTITY, String.valueOf(signedId), null);
        try {
            return PaperPdf.pages(pdf, document.getStatus().mark());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public FileContent file(Long userId, Long signedId, DocumentFormat format) {
        if (format != DocumentFormat.PDF) {
            throw new ValidationException("환자에게 드리는 문서는 PDF 로만 받을 수 있습니다.");
        }
        SignedDocumentEntity document = readable(userId, signedId);
        byte[] content = verified(file(document, format));
        transaction.executeWithoutResult(status -> recordPrint(userId, document, format));
        String name = printName(document);
        printLog.recordFile(name, format.extension());
        return new FileContent(content, format, name + "." + format.extension());
    }

    public byte[] print(Long userId, List<Long> signedIds) {
        List<SignedDocumentEntity> documents = signedIds.stream().distinct().map(id -> readable(userId, id)).toList();
        List<byte[]> contents = documents.stream().map(document -> verified(file(document, DocumentFormat.PDF))).toList();
        byte[] merged;
        try {
            merged = PaperPdf.merge(contents);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        transaction.executeWithoutResult(status -> documents.stream()
                .sorted(Comparator.comparing(SignedDocumentEntity::getDocumentKind).thenComparing(SignedDocumentEntity::getSourceId)
                        .thenComparing(SignedDocumentEntity::getSignedId))
                .forEach(document -> recordPrint(userId, document, DocumentFormat.PDF)));
        documents.forEach(document -> printLog.recordFile(printName(document), DocumentFormat.PDF.extension()));
        return merged;
    }

    private void recordPrint(Long userId, SignedDocumentEntity document, DocumentFormat format) {
        entityManager.clear();
        if (documentRepository.lockDocument(document.getSignedId(), document.getInttCd()).orElseThrow().getStatus()
                != SignedDocumentStatus.ISSUED) {
            throw new BusinessException("취소했거나 변경 전인 문서는 조회만 할 수 있습니다.");
        }
        auditService.logAuditRequired(userId, "DOCUMENT_PRINT", AUDIT_ENTITY, String.valueOf(document.getSignedId()), null,
                "format=" + format + " version=" + document.getVersionNo(), null, null);
        entityManager.flush();
    }

    private static String printName(SignedDocumentEntity document) {
        return document.getDocumentKind().title() + "_" + document.getSourceId() + "_" + document.getVersionNo() + "판";
    }

    private void requireIssuer(Long userId, SignedDocumentKind kind) {
        if (kind.signed()) {
            MedicalActGuard.requireClinician();
            if (membershipQuery.requireActor(userId).getRole() != RoleType.DOCTOR) {
                throw new ForbiddenException("서명하는 문서는 담당 의사만 미리 보고 발급할 수 있습니다.");
            }
        } else {
            requireDesk(membershipQuery.requireActor(userId).getRole());
        }
    }

    private void holdDesk(Long userId) {
        membershipQuery.lockMembership(userId, TenantContext.requireTenantId());
        membershipQuery.requireActor(userId);
        requireDesk(membershipQuery.lockActiveRole(userId).orElse(null));
    }

    static void requireDesk(RoleType role) {
        if (role != RoleType.STAFF && role != RoleType.ADMIN) {
            throw new ForbiddenException("진료비 세부산정내역서는 원무와 관리자만 발급하고 취소할 수 있습니다.");
        }
    }

    private static void requireSignatureChoice(SignedDocumentRequest request) {
        if (request.kind().signed() != (request.signatureId() != null)) {
            throw new BusinessException("미리보기를 먼저 확인해 주세요.");
        }
    }

    private String issuedText(Long userId, SignedDocumentKind kind, LocalDateTime signedAt) {
        return signedAt.format(TIME) + (kind.signed() ? "" : "   발급자 " + membershipQuery.requireActor(userId).getName());
    }

    private SignedDocumentResponse record(Long userId, SignedDocumentRequest request, LocalDateTime signedAt, List<Stored> files) {
        source(request.kind()).lock(request.sourceId());
        if (request.kind().signed()) {
            signatureService.requireSigner(userId, request.signatureId());
            licenseQuery.holdForSigning(userId);
        } else {
            holdDesk(userId);
        }
        entityManager.clear();
        PaperDraft draft = ownDraft(userId, request.kind(), request.sourceId());
        requireNoProblem(request.kind(), draft);
        requireSame(draft, request);
        String institution = TenantContext.requireTenantId();
        documentRepository.lockActive(sourceKey(request.kind(), request.sourceId())).ifPresent(issued -> {
            if (issued.getContentSha256().equals(request.contentSha256())) {
                throw new DuplicateException("같은 내용으로 이미 발급한 문서가 있습니다.");
            }
            cancelService.supersede(userId, issued, "새 판 발급");
        });
        SignedDocumentEntity previous = documentRepository.findByInttCdAndDocumentKindAndSourceIdOrderByVersionNoDesc(
                institution, request.kind(), request.sourceId()).stream().findFirst().orElse(null);
        int versionNo = previous == null ? 1 : previous.getVersionNo() + 1;
        SignedDocumentEntity document = documentRepository.saveAndFlush(SignedDocumentEntity.issue(institution, request.kind(),
                request.sourceId(), versionNo, draft.patientNo(), draft.sheet(), request.signatureId(), userId,
                membershipQuery.requireActor(userId).getName(), signedAt));
        fileRepository.saveAllAndFlush(files.stream().map(file -> SignedDocumentFileEntity.of(document.getSignedId(),
                file.format(), file.objectKey(), file.sha256(), file.content().length)).toList());
        auditService.logAuditRequired(userId, request.kind().signed() ? "DOCUMENT_SIGN" : "DOCUMENT_ISSUE", AUDIT_ENTITY, String.valueOf(document.getSignedId()), null,
                "kind=" + request.kind() + " source=" + request.sourceId() + " version=" + versionNo
                        + (previous == null ? "" : " previous=" + previous.getSignedId())
                        + " signature=" + request.signatureId() + " sha256=" + files.get(0).sha256(), null, null);
        return responses(previous == null ? List.of(document) : List.of(document, previous)).get(0);
    }

    private List<Stored> files(SignedDocumentRequest request, PaperDraft draft, SigningImage signature, String issued) {
        String folder = "signed-documents/%s/%s/%d/%s.".formatted(TenantContext.requireTenantId(),
                request.kind().name().toLowerCase(Locale.ROOT), request.sourceId(), UUID.randomUUID());
        try {
            List<Stored> files = new ArrayList<>();
            files.add(stored(folder, DocumentFormat.PDF, PaperPdf.write(draft.sheet(),
                    signature == null ? null : signature.png(), issued, null)));
            for (DocumentFormat copy : List.of(DocumentFormat.DOCX, DocumentFormat.HWP)) {
                files.add(stored(folder, copy, exporter.write(draft.sheet().editableCopy(issued), copy)));
            }
            return files;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Stored stored(String folder, DocumentFormat format, byte[] content) {
        return new Stored(format, folder + format.extension(), content, sha256(content));
    }

    private void store(Stored file) {
        storage.put(file.objectKey(), file.content(), file.format().contentType());
        if (!sha256(storage.get(file.objectKey())).equals(file.sha256())) {
            throw new BusinessException("저장한 문서가 만든 것과 달라 발급하지 않았습니다. 다시 시도해 주세요.");
        }
    }

    private void recover(Long userId, SignedDocumentRequest request, List<Stored> files, RuntimeException cause) {
        boolean issued = false;
        for (Stored file : files) {
            try {
                boolean recorded = Boolean.TRUE.equals(transaction.execute(status ->
                        fileRepository.lockByObjectKey(file.objectKey()).isPresent()));
                issued |= recorded;
                if (!recorded) {
                    storage.delete(file.objectKey());
                }
            } catch (RuntimeException e) {
                log.error("발급하지 못한 문서 파일을 정리하지 못했습니다. 위치: {} 원인 종류: {}", file.objectKey(),
                        e.getClass().getSimpleName());
            }
        }
        if (issued) {
            return;
        }
        try {
            transaction.executeWithoutResult(status -> auditService.logAuditRequired(userId, "DOCUMENT_SIGN_FAILED",
                    AUDIT_ENTITY, request.kind() + ":" + request.sourceId(), null,
                    "cause=" + cause.getClass().getSimpleName(), null, null));
        } catch (RuntimeException e) {
            log.error("문서 발급 실패를 감사 기록에 남기지 못했습니다. 원인 종류: {}", e.getClass().getSimpleName());
        }
    }

    private PaperDraft ownDraft(Long userId, SignedDocumentKind kind, Long sourceId) {
        PaperDraft draft = source(kind).draft(sourceId);
        if (kind.signed() && !userId.equals(draft.doctorId())) {
            throw new ForbiddenException("담당 의사 본인만 서명할 수 있습니다.");
        }
        return draft;
    }

    private PaperSource source(SignedDocumentKind kind) {
        return Objects.requireNonNull(sources.get(kind), "문서 종류");
    }

    private static List<String> problems(SignedDocumentKind kind, PaperDraft draft) {
        List<String> problems = new ArrayList<>(draft.problems());
        if (kind.signed() && draft.sheet().signer().license().isBlank()) {
            problems.add("서명에 쓸 수 있는 면허번호가 없습니다. 직원 관리 담당자에게 등록을 요청하고 내 정보에서 확인한 뒤 시스템 관리자 승인을 받아 주세요.");
        }
        return problems;
    }

    private static void requireNoProblem(SignedDocumentKind kind, PaperDraft draft) {
        problems(kind, draft).stream().findFirst().ifPresent(problem -> {
            throw new BusinessException(problem);
        });
    }

    private static void requireSame(PaperDraft draft, SignedDocumentRequest request) {
        if (!draft.sheet().contentSha256().equals(request.contentSha256())) {
            throw new DuplicateException("미리보기 뒤에 문서 내용이 바뀌었습니다. 다시 확인해 주세요.");
        }
    }

    private void requireReader(Long userId, SignedDocumentKind kind) {
        if (!kind.readableBy(membershipQuery.requireActor(userId).getRole())) {
            throw new ForbiddenException(kind.title() + "을 볼 수 있는 역할이 아닙니다.");
        }
    }

    private SignedDocumentEntity readable(Long userId, Long signedId) {
        SignedDocumentEntity document = documentRepository
                .findBySignedIdAndInttCd(signedId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("서명한 문서를 찾을 수 없습니다."));
        requireReader(userId, document.getDocumentKind());
        return document;
    }

    private SignedDocumentFileEntity file(SignedDocumentEntity document, DocumentFormat format) {
        return fileRepository.findBySignedIdAndFileFormat(document.getSignedId(), format)
                .orElseThrow(() -> new NotFoundException("이 형식으로 보관한 파일이 없습니다."));
    }

    private byte[] verified(SignedDocumentFileEntity file) {
        byte[] content = storage.get(file.getObjectKey());
        if (content == null || !sha256(content).equals(file.getSha256())) {
            throw new BusinessException("보관한 문서가 발급한 것과 다릅니다. 출력하지 말고 시스템 운영자에게 알려 주세요.");
        }
        return content;
    }

    private List<SignedDocumentResponse> responses(List<SignedDocumentEntity> documents) {
        Map<Long, List<SignedDocumentFileEntity>> files = fileRepository.findBySignedIdInOrderByFileId(
                        documents.stream().map(SignedDocumentEntity::getSignedId).toList()).stream()
                .collect(Collectors.groupingBy(SignedDocumentFileEntity::getSignedId));
        Map<Long, String> names = membershipQuery.findAllById(documents.stream().map(SignedDocumentEntity::getEndedBy)
                .filter(Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getName));
        Map<Integer, Long> versions = documents.stream()
                .collect(Collectors.toMap(SignedDocumentEntity::getVersionNo, SignedDocumentEntity::getSignedId));
        return documents.stream().map(document -> SignedDocumentResponse.of(document, versions.get(document.getVersionNo() - 1),
                files.getOrDefault(document.getSignedId(), List.of()), names.get(document.getEndedBy()))).toList();
    }

    private String sourceKey(SignedDocumentKind kind, Long sourceId) {
        return SignedDocumentEntity.sourceKey(TenantContext.requireTenantId(), kind, sourceId);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
