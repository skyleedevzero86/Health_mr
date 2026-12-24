package com.sleekydz86.support.board.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.board.dto.request.CommentCreateRequest;
import com.sleekydz86.support.board.dto.response.CommentResponse;
import com.sleekydz86.support.board.service.BoardCommentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@Tag(name = "게시글 댓글")
@RestController
@RequestMapping("/api/boards/{boardId}/comments")
@RequiredArgsConstructor
public class BoardCommentController {

    private final BoardCommentService boardCommentService;

    @Operation(summary = "댓글 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole
    public ResponseEntity<Map<String, Object>> createComment(
            @AuthUser Long userId,
            @PathVariable Long boardId,
            @Valid @RequestBody CommentCreateRequest request) {
        CommentResponse response = boardCommentService.createComment(boardId, userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "댓글 작성 성공",
                "data", response
        ));
    }

    @Operation(summary = "댓글 목록 조회")
    @GetMapping
    @AuthRole
    public ResponseEntity<Map<String, Object>> getComments(
            @AuthUser Long userId,
            @PathVariable Long boardId) {
        List<CommentResponse> responses = boardCommentService.getComments(boardId, userId);
        return ResponseEntity.ok(Map.of(
                "message", "댓글 조회 성공",
                "data", responses
        ));
    }

    @Operation(summary = "댓글 수정")
    @PutMapping("/{commentId}")
    @AuthRole
    public ResponseEntity<Map<String, Object>> updateComment(
            @AuthUser Long userId,
            @PathVariable Long boardId,
            @PathVariable Long commentId,
            @Valid @RequestBody CommentCreateRequest request) {
        CommentResponse response = boardCommentService.updateComment(commentId, userId, request.getContent());
        return ResponseEntity.ok(Map.of(
                "message", "댓글 수정 성공",
                "data", response
        ));
    }

    @Operation(summary = "댓글 삭제")
    @DeleteMapping("/{commentId}")
    @AuthRole
    public ResponseEntity<Map<String, Object>> deleteComment(
            @AuthUser Long userId,
            @PathVariable Long boardId,
            @PathVariable Long commentId) {
        boardCommentService.deleteComment(commentId, userId);
        return ResponseEntity.ok(Map.of(
                "message", "댓글 삭제 성공"
        ));
    }
}

