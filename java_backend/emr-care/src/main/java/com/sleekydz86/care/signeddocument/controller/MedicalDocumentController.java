package com.sleekydz86.care.signeddocument.controller;

import com.sleekydz86.care.signeddocument.dto.MedicalDocumentItem;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentSearch;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentState;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.service.MedicalDocumentSearchService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Parameter;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@Tag(name = "의료 문서 관리")
@RestController
@RequestMapping("/api/medical-documents")
@RequiredArgsConstructor
public class MedicalDocumentController {

    private final MedicalDocumentSearchService searchService;

    @Operation(summary = "의료 문서 목록",
            description = "처방전과 의사소견서와 진단서와 진료확인서와 진료비 세부산정내역서와 검사결과지를 종류마다 찾고 가장 최근 발급 상태를 함께 준다. 확정하지 않은 처방은 나오지 않는다. "
                    + "처방전은 의사와 간호사와 약사와 관리자가 보고 소견서와 진단서와 진료확인서는 의사와 간호사와 원무와 관리자가 본다. "
                    + "세부산정내역서는 원무와 관리자가 보고 검사결과지는 의사와 간호사와 의무기록과 관리자가 본다. 검사결과지는 확정한 결과가 있는 진료만 나온다. "
                    + "발급 기간을 넣으면 정식 발급한 문서만 나온다. 지금 병원 것만 나오고 조회 기록을 남긴다")
    @GetMapping
    @AuthRole({"DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "STAFF", "ADMIN"})
    public ResponseEntity<Page<MedicalDocumentItem>> sources(
            @AuthUser Long userId,
            @RequestParam("kind") SignedDocumentKind kind,
            @Parameter(description = "환자 번호") @RequestParam(value = "patientNo", required = false) Long patientNo,
            @Parameter(description = "환자 이름의 일부") @RequestParam(value = "patientName", required = false) String patientName,
            @Parameter(description = "담당 의사 이름의 일부") @RequestParam(value = "doctorName", required = false) String doctorName,
            @Parameter(description = "진료 기간의 첫날. 진단서는 진단일로 찾는다") @RequestParam(value = "treatedFrom", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate treatedFrom,
            @Parameter(description = "진료 기간의 끝날") @RequestParam(value = "treatedTo", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate treatedTo,
            @Parameter(description = "정식 발급한 기간의 첫날") @RequestParam(value = "issuedFrom", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate issuedFrom,
            @Parameter(description = "정식 발급한 기간의 끝날") @RequestParam(value = "issuedTo", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate issuedTo,
            @Parameter(description = "서명한 적이 있으면 true 없으면 false") @RequestParam(value = "signed", required = false) Boolean signed,
            @Parameter(description = "발급 상태") @RequestParam(value = "state", required = false) MedicalDocumentState state,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(searchService.sources(userId, kind,
                new MedicalDocumentSearch(patientNo, patientName, doctorName, treatedFrom, treatedTo, issuedFrom, issuedTo, signed, state), pageable));
    }

    @Operation(summary = "문서 발급 이력",
            description = "정식으로 발급한 문서를 판마다 한 줄씩 준다. 변경 전 문서와 취소한 것도 나온다. "
                    + "kind 를 비우면 역할이 볼 수 있는 종류만 모아서 준다. 지금 병원 것만 나오고 조회 기록을 남긴다")
    @GetMapping("/history")
    @AuthRole({"DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "STAFF", "ADMIN"})
    public ResponseEntity<Page<MedicalDocumentItem>> issued(
            @AuthUser Long userId,
            @RequestParam(value = "kind", required = false) SignedDocumentKind kind,
            @Parameter(description = "환자 번호") @RequestParam(value = "patientNo", required = false) Long patientNo,
            @Parameter(description = "환자 이름의 일부") @RequestParam(value = "patientName", required = false) String patientName,
            @Parameter(description = "담당 의사 이름의 일부") @RequestParam(value = "doctorName", required = false) String doctorName,
            @Parameter(description = "정식 발급한 기간의 첫날") @RequestParam(value = "issuedFrom", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate issuedFrom,
            @Parameter(description = "정식 발급한 기간의 끝날") @RequestParam(value = "issuedTo", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate issuedTo,
            @Parameter(description = "발급 상태") @RequestParam(value = "state", required = false) MedicalDocumentState state,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(searchService.issued(userId, kind,
                new MedicalDocumentSearch(patientNo, patientName, doctorName, null, null, issuedFrom, issuedTo, null, state), pageable));
    }
}
