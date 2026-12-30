package com.sleekydz86.care.opinion.controller;

import com.sleekydz86.care.opinion.dto.MedicalOpinionRequest;
import com.sleekydz86.care.opinion.dto.MedicalOpinionResponse;
import com.sleekydz86.care.opinion.service.MedicalOpinionService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "의사소견서")
@RestController
@RequestMapping("/api/opinions")
@RequiredArgsConstructor
public class MedicalOpinionController {

    private final MedicalOpinionService opinionService;

    @Operation(summary = "진료의 소견서 목록", description = "의사와 간호사와 원무와 관리자가 본다. 조회 기록을 남긴다")
    @GetMapping
    @AuthRole({"DOCTOR", "NURSE", "STAFF", "ADMIN"})
    public ResponseEntity<List<MedicalOpinionResponse>> list(@AuthUser Long userId, @RequestParam("treatmentId") Long treatmentId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(opinionService.list(userId, treatmentId));
    }

    @Operation(summary = "소견서 작성", description = "진료의 담당 의사만 쓴다. 정식 문서는 따로 서명해서 발급한다")
    @ApiResponse(responseCode = "201", description = "작성됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"DOCTOR"})
    public ResponseEntity<MedicalOpinionResponse> write(@AuthUser Long userId, @RequestParam("treatmentId") Long treatmentId,
                                                        @Valid @RequestBody MedicalOpinionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(opinionService.write(userId, treatmentId, request));
    }

    @Operation(summary = "소견서 고치기",
            description = "작성한 의사만 고친다. 열었을 때의 수정 번호를 함께 보내고 그사이 바뀌었으면 409 를 준다. "
                    + "이미 발급한 문서는 바뀌지 않으며 다시 서명하면 새 판이 된다")
    @PutMapping("/{opinionId}")
    @AuthRole({"DOCTOR"})
    public ResponseEntity<MedicalOpinionResponse> change(@AuthUser Long userId, @PathVariable("opinionId") Long opinionId,
                                                         @Valid @RequestBody MedicalOpinionRequest request) {
        return ResponseEntity.ok(opinionService.change(userId, opinionId, request));
    }
}
