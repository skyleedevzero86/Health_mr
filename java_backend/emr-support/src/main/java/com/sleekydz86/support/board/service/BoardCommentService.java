package com.sleekydz86.support.board.service;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.support.board.dto.request.CommentCreateRequest;
import com.sleekydz86.support.board.dto.response.CommentResponse;
import com.sleekydz86.support.board.entity.BoardCommentEntity;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.repository.BoardCommentRepository;
import com.sleekydz86.support.board.repository.BoardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardCommentService implements BaseService<BoardCommentEntity, Long> {

    private final BoardCommentRepository boardCommentRepository;
    private final BoardRepository boardRepository;
    private final UserRepository userRepository;
    private final BoardAccessPolicy boardAccessPolicy;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommentResponse createComment(Long boardId, Long userId, CommentCreateRequest request) {
        UserEntity author = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        BoardEntity board = boardAccessPolicy.requireReadable(boardRepository.lockByBoardId(boardId)
                .orElseThrow(() -> new NotFoundException(BoardAccessPolicy.NOT_FOUND_MESSAGE)), author);

        BoardCommentEntity parentComment = null;
        if (request.getParentCommentId() != null) {
            parentComment = boardCommentRepository.findByCommentId(request.getParentCommentId())
                    .filter(parent -> parent.getBoard() != null && boardId.equals(parent.getBoard().getBoardId()))
                    .orElseThrow(() -> new NotFoundException("부모 댓글을 찾을 수 없습니다."));
        }

        BoardCommentEntity comment = BoardCommentEntity.builder()
                .board(board)
                .author(author)
                .parentComment(parentComment)
                .content(request.getContent())
                .build();

        BoardCommentEntity saved = boardCommentRepository.save(comment);
        board.increaseCommentCount();
        boardRepository.save(board);

        return CommentResponse.from(saved);
    }

    public List<CommentResponse> getComments(Long boardId, Long userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        BoardEntity board = loadReadableBoard(boardId, user);
        List<BoardCommentEntity> comments;
        if (boardAccessPolicy.isSharedNotice(board)) {
            String institution = boardAccessPolicy.currentInstitution();
            comments = institution == null ? List.of()
                    : boardCommentRepository.findByBoard_BoardIdAndInttCdAndDeletedFalseOrderByCreatedAtAsc(boardId, institution);
        } else {
            comments = boardCommentRepository.findByBoard_BoardIdAndDeletedFalseOrderByCreatedAtAsc(boardId);
        }
        return comments.stream()
                .map(CommentResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommentResponse updateComment(Long commentId, Long userId, String content) {
        boardCommentRepository.findBoardIdByCommentId(commentId).flatMap(boardRepository::lockByBoardId)
                .orElseThrow(() -> new NotFoundException("댓글을 찾을 수 없습니다."));
        BoardCommentEntity comment = boardCommentRepository.findByCommentId(commentId)
                .orElseThrow(() -> new NotFoundException("댓글을 찾을 수 없습니다."));

        requireCommentBoardReadable(comment, userId);

        if (Boolean.TRUE.equals(comment.getDeleted())) {
            throw new NotFoundException("댓글을 찾을 수 없습니다.");
        }

        if (!comment.isWrittenBy(userId)) {
            throw new com.sleekydz86.core.common.exception.custom.ForbiddenException("댓글을 수정할 권한이 없습니다.");
        }

        comment.update(content);
        return CommentResponse.from(comment);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteComment(Long commentId, Long userId) {
        boardCommentRepository.findBoardIdByCommentId(commentId).flatMap(boardRepository::lockByBoardId)
                .orElseThrow(() -> new NotFoundException("댓글을 찾을 수 없습니다."));
        BoardCommentEntity comment = boardCommentRepository.findByCommentId(commentId)
                .orElseThrow(() -> new NotFoundException("댓글을 찾을 수 없습니다."));

        requireCommentBoardReadable(comment, userId);

        if (Boolean.TRUE.equals(comment.getDeleted())) {
            throw new NotFoundException("댓글을 찾을 수 없습니다.");
        }

        if (!comment.isWrittenBy(userId)) {
            throw new com.sleekydz86.core.common.exception.custom.ForbiddenException("댓글을 삭제할 권한이 없습니다.");
        }

        comment.delete();
        comment.getBoard().decreaseCommentCount();
        boardRepository.save(comment.getBoard());
    }

    private BoardEntity loadReadableBoard(Long boardId, UserEntity user) {
        BoardEntity board = boardRepository.findByBoardId(boardId)
                .orElseThrow(() -> new NotFoundException(BoardAccessPolicy.NOT_FOUND_MESSAGE));
        return boardAccessPolicy.requireReadable(board, user);
    }

    private void requireCommentBoardReadable(BoardCommentEntity comment, Long userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        try {
            boardAccessPolicy.requireReadable(comment.getBoard(), user);
        } catch (NotFoundException e) {
            throw new NotFoundException("댓글을 찾을 수 없습니다.");
        }
    }
}
