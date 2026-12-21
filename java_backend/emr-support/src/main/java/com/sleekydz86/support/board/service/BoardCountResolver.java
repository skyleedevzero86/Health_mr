package com.sleekydz86.support.board.service;

import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.repository.BoardCommentRepository;
import com.sleekydz86.support.board.repository.BoardLikeRepository;
import com.sleekydz86.support.board.repository.BoardViewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BoardCountResolver {

    public record Counts(long views, long likes, long comments) {
    }

    private final BoardAccessPolicy boardAccessPolicy;
    private final BoardViewRepository boardViewRepository;
    private final BoardLikeRepository boardLikeRepository;
    private final BoardCommentRepository boardCommentRepository;

    public Counts of(BoardEntity board) {
        if (!boardAccessPolicy.isSharedNotice(board)) {
            return new Counts(nz(board.getViewCount()), nz(board.getLikeCount()), nz(board.getCommentCount()));
        }
        String institution = boardAccessPolicy.currentInstitution();
        if (institution == null) {
            return new Counts(0, 0, 0);
        }
        Long id = board.getBoardId();
        return new Counts(
                boardViewRepository.countByBoard_BoardIdAndInttCd(id, institution),
                boardLikeRepository.countByBoard_BoardIdAndInttCd(id, institution),
                boardCommentRepository.countByBoard_BoardIdAndInttCdAndDeletedFalse(id, institution));
    }

    private static long nz(Long value) {
        return value == null ? 0L : value;
    }
}
