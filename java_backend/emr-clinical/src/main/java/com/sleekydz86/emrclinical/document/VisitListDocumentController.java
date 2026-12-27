package com.sleekydz86.emrclinical.document;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.document.DocumentExporter;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentPeriod;
import com.sleekydz86.core.file.document.ListDocument;
import com.sleekydz86.core.file.document.ListDocumentRequest;
import com.sleekydz86.core.file.document.ListDocumentService;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

@Tag(name = "목록 문서")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class VisitListDocumentController {

    private static final String RULE = "엑셀이나 PDF 나 한글이나 워드 문서로 준다. 하루나 최대 7일이나 한 달 전체만 고를 수 있다. "
            + "한 번에 3,000건까지 만들고 누가 받았는지 조회 기록을 남긴다";
    private static final String FORMAT_RULE = "xlsx, pdf, hwp, docx 가운데 하나";

    private final ListDocumentService listDocumentService;
    private final DocumentExporter documentExporter;
    private final PatientService patientService;

    @Operation(summary = "접수 내역 문서 내려받기", description = RULE)
    @GetMapping("/check-in/document")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public void checkIns(
            @AuthUser Long userId,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) CheckInStatus status,
            @RequestParam(required = false) String reason,
            HttpServletResponse response) throws IOException {
        send(VisitListDocuments.CHECK_INS, userId, format, startDate, endDate, patientNo, status, reason, response);
    }

    @Operation(summary = "예약 내역 문서 내려받기", description = RULE)
    @GetMapping("/reservation/document")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public void reservations(
            @AuthUser Long userId,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) ReservationStatus status,
            @RequestParam(required = false) String reason,
            HttpServletResponse response) throws IOException {
        send(VisitListDocuments.RESERVATIONS, userId, format, startDate, endDate, patientNo, status, reason, response);
    }

    @Operation(summary = "진료 내역 문서 내려받기", description = RULE)
    @GetMapping("/treatment/document")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public void treatments(
            @AuthUser Long userId,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) TreatmentStatus status,
            @RequestParam(required = false) String reason,
            HttpServletResponse response) throws IOException {
        send(VisitListDocuments.TREATMENTS, userId, format, startDate, endDate, patientNo, status, reason, response);
    }

    @Operation(summary = "처방 내역 문서 내려받기", description = RULE)
    @GetMapping("/prescription/document")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE", "PHARMACIST" })
    public void prescriptions(
            @AuthUser Long userId,
            @Parameter(description = FORMAT_RULE) @RequestParam(required = false) String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) PrescriptionStatus status,
            @RequestParam(required = false) String reason,
            HttpServletResponse response) throws IOException {
        send(VisitListDocuments.PRESCRIPTIONS, userId, format, startDate, endDate, patientNo, status, reason, response);
    }

    private void send(ListDocument list, Long userId, String format, LocalDate startDate, LocalDate endDate, Long patientNo,
                      Enum<?> status, String reason, HttpServletResponse response) throws IOException {
        DocumentFormat chosen = DocumentFormat.of(format);
        DocumentPeriod period = DocumentPeriod.of(startDate, endDate);
        if (patientNo != null) {
            patientService.getPatientInInstitution(patientNo);
        }
        Map<String, Object> filters = new HashMap<>();
        filters.put("patientNo", patientNo);
        filters.put("status", status);
        documentExporter.send(
                listDocumentService.read(list, new ListDocumentRequest(userId, chosen, period, filters, list.label(status), reason)),
                chosen, period.fileName(list.title()), response);
    }
}
