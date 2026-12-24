package com.sleekydz86.domain.message.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.domain.message.dto.MessageListResponse;
import com.sleekydz86.domain.message.dto.MessageResponse;
import com.sleekydz86.domain.message.dto.MessageSendRequest;
import com.sleekydz86.domain.message.service.MessageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@Tag(name = "쪽지")
@RestController
@RequestMapping("/api/messages")
@RequiredArgsConstructor
public class MessageController {

    private final MessageService messageService;

    @Operation(summary = "쪽지 보내기")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole
    public ResponseEntity<Map<String, Object>> sendMessage(
            @AuthUser Long senderId,
            @Valid @RequestBody MessageSendRequest request) {
        MessageResponse response = messageService.sendMessage(senderId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "메시지 전송 성공",
                "data", response
        ));
    }

    @Operation(summary = "쪽지 상세 조회")
    @GetMapping("/{messageId}")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getMessage(
            @AuthUser Long userId,
            @PathVariable Long messageId) {
        MessageResponse response = messageService.getMessage(messageId, userId);
        return ResponseEntity.ok(Map.of(
                "message", "메시지 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "보낸 쪽지 조회")
    @GetMapping("/sent")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getSentMessages(@AuthUser Long userId) {
        MessageListResponse response = messageService.getSentMessages(userId);
        return ResponseEntity.ok(Map.of(
                "message", "보낸 메시지 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "받은 쪽지 조회")
    @GetMapping("/received")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getReceivedMessages(@AuthUser Long userId) {
        MessageListResponse response = messageService.getReceivedMessages(userId);
        return ResponseEntity.ok(Map.of(
                "message", "받은 메시지 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "내 쪽지 전체 조회")
    @GetMapping("/all")
    @AuthRole
    public ResponseEntity<Map<String, Object>> getAllMessages(@AuthUser Long userId) {
        MessageListResponse response = messageService.getAllMessages(userId);
        return ResponseEntity.ok(Map.of(
                "message", "전체 메시지 조회 성공",
                "data", response
        ));
    }

    @Operation(summary = "쪽지 삭제")
    @DeleteMapping("/{messageId}")
    @AuthRole
    public ResponseEntity<Map<String, Object>> deleteMessage(
            @AuthUser Long userId,
            @PathVariable Long messageId) {
        messageService.deleteMessage(messageId, userId);
        return ResponseEntity.ok(Map.of(
                "message", "메시지 삭제 성공"
        ));
    }
}

