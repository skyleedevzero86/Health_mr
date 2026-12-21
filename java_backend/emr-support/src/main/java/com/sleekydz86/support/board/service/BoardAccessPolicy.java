package com.sleekydz86.support.board.service;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.strategy.BoardPermissionStrategy;
import com.sleekydz86.support.board.type.BoardType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class BoardAccessPolicy {

    public static final String NOT_FOUND_MESSAGE = "게시판을 찾을 수 없습니다.";

    private final List<BoardPermissionStrategy> permissionStrategies;

    public String currentInstitution() {
        String tenantId = TenantContext.getTenantId();
        return tenantId == null || tenantId.isBlank() ? null : tenantId;
    }

    public String requireInstitution() {
        String tenantId = currentInstitution();
        if (tenantId == null) {
            throw new ForbiddenException(TenantContext.MISSING_TENANT_MESSAGE);
        }
        return tenantId;
    }

    public boolean isSharedNotice(BoardEntity board) {
        return board.getInttCd() == null && board.getBoardType() == BoardType.NOTICE;
    }

    public boolean inInstitutionScope(BoardEntity board) {
        if (board.getInttCd() == null) {
            return isSharedNotice(board);
        }
        String tenantId = currentInstitution();
        return tenantId != null && tenantId.equals(board.getInttCd());
    }

    public Long departmentOf(UserEntity user) {
        return user.getDepartment() != null ? user.getDepartment().getId() : null;
    }

    public boolean seesAllDepartments(UserEntity user) {
        return user.isAdmin();
    }

    public Long resolveDepartmentFilter(UserEntity user, BoardType boardType, Long requestedDepartmentId) {
        if (boardType != BoardType.DEPARTMENT || requestedDepartmentId == null) {
            return null;
        }
        if (seesAllDepartments(user)) {
            return requestedDepartmentId;
        }
        Long own = departmentOf(user);
        if (own == null || !own.equals(requestedDepartmentId)) {
            throw new ForbiddenException("다른 부서 게시판은 조회할 수 없습니다.");
        }
        return own;
    }

    public BoardEntity requireReadable(BoardEntity board, UserEntity user) {
        if (board == null || Boolean.TRUE.equals(board.getDeleted()) || !inInstitutionScope(board)) {
            throw new NotFoundException(NOT_FOUND_MESSAGE);
        }
        if (board.isExpiredAt(java.time.LocalDate.now()) && !user.isAdmin()) {
            throw new NotFoundException(NOT_FOUND_MESSAGE);
        }
        if (!strategyFor(board.getBoardType()).canRead(board, user, departmentOf(user))) {
            throw new ForbiddenException("게시판을 조회할 권한이 없습니다.");
        }
        return board;
    }

    public BoardPermissionStrategy strategyFor(BoardType boardType) {
        return permissionStrategies.stream()
                .filter(strategy -> strategy.supports(boardType))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("지원하지 않는 게시판 타입입니다: " + boardType));
    }

    private static final java.util.Set<String> SORTABLE = java.util.Set.of(
            "createdAt", "updatedAt", "title", "viewCount", "likeCount", "commentCount", "boardId");

    public org.springframework.data.domain.Sort safeSort(org.springframework.data.domain.Sort requested) {
        org.springframework.data.domain.Sort stable = org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Direction.DESC, "createdAt");
        if (requested == null || !requested.isSorted()) {
            return stable;
        }
        java.util.List<org.springframework.data.domain.Sort.Order> allowed = requested.stream()
                .filter(order -> SORTABLE.contains(order.getProperty()))
                .toList();
        return allowed.isEmpty() ? stable : org.springframework.data.domain.Sort.by(allowed);
    }

    public static String likePattern(String word) {
        String escaped = word.toLowerCase(java.util.Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }
}
