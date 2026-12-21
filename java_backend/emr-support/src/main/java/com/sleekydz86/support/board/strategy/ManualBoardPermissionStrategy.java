package com.sleekydz86.support.board.strategy;

import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.type.BoardType;
import org.springframework.stereotype.Component;

@Component
public class ManualBoardPermissionStrategy implements BoardPermissionStrategy {

    @Override
    public boolean supports(BoardType boardType) {
        return boardType == BoardType.MANUAL;
    }

    @Override
    public boolean canCreate(UserEntity user, Long departmentId) {
        return isEditor(user);
    }

    @Override
    public boolean canRead(BoardEntity board, UserEntity user, Long departmentId) {
        return true;
    }

    @Override
    public boolean canUpdate(BoardEntity board, UserEntity user) {
        return isEditor(user);
    }

    @Override
    public boolean canDelete(BoardEntity board, UserEntity user) {
        return isEditor(user);
    }

    private boolean isEditor(UserEntity user) {
        return user.getRole() == RoleType.ADMIN || user.getRole() == RoleType.STAFF;
    }
}
