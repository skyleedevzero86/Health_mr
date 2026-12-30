package com.sleekydz86.care.signature.dto;

import com.sleekydz86.care.signature.entity.SignatureEndReason;
import com.sleekydz86.care.signature.entity.SignatureMethod;
import com.sleekydz86.care.signature.entity.StaffSignatureEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "내 서명의 상태와 이력. 그림은 들어 있지 않음")
public record MySignatureResponse(
        @Schema(description = "지금 쓰는 서명이 있는지") boolean registered,
        @Schema(description = "최근 것부터 놓은 등록 이력") List<Version> versions) {

    @Schema(name = "MySignatureVersion", description = "서명 판 하나")
    public record Version(
            @Schema(description = "서명 판 번호") int versionNo,
            @Schema(description = "등록 방법. DRAW 는 직접 그림, UPLOAD 는 사진") SignatureMethod method,
            @Schema(description = "지금 쓰는 서명인지") boolean active,
            @Schema(description = "등록한 시각") LocalDateTime createdAt,
            @Schema(description = "사용이 끝난 시각. 쓰는 중이면 없음") LocalDateTime endedAt,
            @Schema(description = "끝난 까닭. CHANGED 는 변경, STOPPED 는 사용 중지. 쓰는 중이면 없음") SignatureEndReason endReason) {
    }

    public static MySignatureResponse of(List<StaffSignatureEntity> signatures) {
        return new MySignatureResponse(signatures.stream().anyMatch(StaffSignatureEntity::isActive),
                signatures.stream().map(signature -> new Version(signature.getVersionNo(), signature.getMethod(),
                        signature.isActive(), signature.getCreatedAt(), signature.getEndedAt(),
                        signature.getEndReason())).toList());
    }
}
