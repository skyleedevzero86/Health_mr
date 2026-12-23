package com.sleekydz86.support.board.service;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.support.board.dto.request.BoardCreateRequest;
import com.sleekydz86.support.board.dto.request.BoardUpdateRequest;
import com.sleekydz86.core.file.upload.FileUploadService;
import com.sleekydz86.core.file.storage.FileStorageService;
import com.sleekydz86.support.board.dto.response.BoardDetailResponse;
import com.sleekydz86.support.board.dto.response.BoardFileResponse;
import com.sleekydz86.support.board.dto.response.BoardListResponse;
import com.sleekydz86.support.board.dto.response.BoardResponse;
import com.sleekydz86.support.board.dto.response.BoardViewerResponse;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.entity.BoardFileEntity;
import com.sleekydz86.support.board.entity.BoardHashtagEntity;
import com.sleekydz86.support.board.entity.BoardViewEntity;
import com.sleekydz86.support.board.factory.BoardFactory;
import com.sleekydz86.support.board.factory.HashtagFactory;
import com.sleekydz86.support.board.repository.BoardCommentRepository;
import com.sleekydz86.support.board.repository.BoardFileRepository;
import com.sleekydz86.support.board.repository.BoardHashtagRepository;
import com.sleekydz86.support.board.repository.BoardLikeRepository;
import com.sleekydz86.support.board.repository.BoardRepository;
import com.sleekydz86.support.board.repository.BoardViewRepository;
import com.sleekydz86.support.board.service.domain.BoardDomainService;
import com.sleekydz86.support.board.strategy.BoardPermissionStrategy;
import com.sleekydz86.support.board.type.BoardType;
import com.sleekydz86.support.board.type.NoticeType;
import com.sleekydz86.support.board.valueobject.Hashtag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardService implements BaseService<BoardEntity, Long> {

    private final BoardRepository boardRepository;
    private final BoardLikeRepository boardLikeRepository;
    private final BoardHashtagRepository boardHashtagRepository;
    private final BoardCommentRepository boardCommentRepository;
    private final BoardViewRepository boardViewRepository;
    private final BoardFileRepository boardFileRepository;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final BoardFactory boardFactory;
    private final HashtagFactory hashtagFactory;
    private final BoardDomainService boardDomainService;
    private final List<BoardPermissionStrategy> permissionStrategies;
    private final EventPublisher eventPublisher;
    private final FileUploadService fileUploadService;
    private final BoardAccessPolicy boardAccessPolicy;
    private final BoardCountResolver boardCountResolver;
    private final FileStorageService fileStorageService;

    @Transactional
    public BoardResponse createBoard(Long userId, BoardCreateRequest request) {
        UserEntity author = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));

        DepartmentEntity department = null;
        if (request.getDepartmentId() != null) {
            department = departmentRepository.findById(request.getDepartmentId())
                    .orElseThrow(() -> new NotFoundException("부서를 찾을 수 없습니다."));
        }

        boardDomainService.validateBoardCreate(author, request.getBoardType(), request.getDepartmentId());

        String institution = request.getBoardType() == BoardType.NOTICE
                ? null
                : boardAccessPolicy.requireInstitution();

        BoardEntity board = boardFactory.create(
                author,
                department,
                request.getBoardType(),
                request.getNoticeType(),
                request.getTitle(),
                request.getContent()
        );

        if (request.getEndDate() != null) {
            if (request.getBoardType() != BoardType.NOTICE) {
                throw new ValidationException("종료일은 공지에만 지정할 수 있습니다.");
            }
            if (request.getEndDate().isBefore(java.time.LocalDate.now())) {
                throw new ValidationException("종료일은 오늘 이후여야 합니다.");
            }
            board.changeEndDate(request.getEndDate());
        }

        if (institution != null) {
            board.setInttCd(institution);
        }
        BoardEntity saved = boardRepository.save(board);

        if (request.getHashtags() != null && !request.getHashtags().isEmpty()) {
            List<Hashtag> hashtags = hashtagFactory.createFromStrings(request.getHashtags());
            for (Hashtag hashtag : hashtags) {
                BoardHashtagEntity boardHashtag = BoardHashtagEntity.builder()
                        .board(saved)
                        .hashtag(hashtag)
                        .build();
                boardHashtagRepository.save(boardHashtag);
            }
        }

        eventPublisher.publish(new com.sleekydz86.core.event.domain.BoardCreatedEvent(
                saved.getBoardId(),
                saved.getAuthor().getId(),
                saved.getAuthor().getName(),
                saved.getBoardType().name(),
                saved.getTitle(),
                saved.getCreatedAt()
        ));

        Long fileCount = boardFileRepository.countByBoard_BoardIdAndDeletedFalse(saved.getBoardId());
        return toResponse(saved, fileCount);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BoardDetailResponse getBoard(Long boardId, Long userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        loadReadableBoard(boardId, user);
        if (boardRepository.increaseViewCount(boardId) == 0) {
            throw new NotFoundException(BoardAccessPolicy.NOT_FOUND_MESSAGE);
        }
        BoardEntity board = boardRepository.findByBoardId(boardId)
                .orElseThrow(() -> new NotFoundException(BoardAccessPolicy.NOT_FOUND_MESSAGE));

        if (!boardViewRepository.existsByBoard_BoardIdAndUser_Id(boardId, userId)) {
            BoardViewEntity boardView = BoardViewEntity.builder()
                    .board(board)
                    .user(userRepository.getReferenceById(userId))
                    .build();
            boardViewRepository.save(boardView);
        }

        List<String> hashtags = getHashtags(boardId);
        List<com.sleekydz86.support.board.dto.response.CommentResponse> comments = getComments(board);
        List<BoardFileResponse> files = getFiles(boardId);
        Boolean isLiked = boardLikeRepository.existsByBoard_BoardIdAndUser_Id(boardId, userId);

        BoardCountResolver.Counts counts = boardCountResolver.of(board);
        return BoardDetailResponse.from(board, hashtags, comments, files, isLiked)
                .withCounts(counts.views(), counts.likes(), counts.comments());
    }

    private static final int MAX_KEYWORD_LENGTH = 100;

    private static Pageable withStableOrder(Pageable requested, BoardAccessPolicy policy) {
        Pageable pageable = org.springframework.data.domain.PageRequest.of(
                requested.getPageNumber(), requested.getPageSize(), policy.safeSort(requested.getSort()));
        Sort sort = pageable.getSort();
        if (sort.getOrderFor("boardId") == null) {
            sort = sort.and(Sort.by(Sort.Direction.DESC, "boardId"));
        }
        return org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    public BoardListResponse getBoards(BoardType boardType, Long departmentId, String keyword, Pageable pageable, Long userId) {
        return getBoards(boardType, departmentId, keyword, null, null, pageable, userId);
    }

    public BoardListResponse getBoards(BoardType boardType, Long departmentId, String keyword, String author, String tag,
                                       Pageable pageable, Long userId) {
        String authorWord = author == null ? "" : author.trim();
        String tagWord = tag == null || tag.isBlank() ? null : tag.trim();
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));

        String trimmed = keyword == null ? "" : keyword.trim();
        String word = trimmed.codePointCount(0, trimmed.length()) > MAX_KEYWORD_LENGTH
                ? trimmed.substring(0, trimmed.offsetByCodePoints(0, MAX_KEYWORD_LENGTH))
                : trimmed;
        boolean search = !word.isEmpty();
        pageable = withStableOrder(pageable, boardAccessPolicy);
        Page<BoardEntity> boardPage;

        Long departmentFilter = boardAccessPolicy.resolveDepartmentFilter(user, boardType, departmentId);
        boardPage = boardRepository.findVisibleBoards(
                boardAccessPolicy.currentInstitution(),
                boardType,
                boardAccessPolicy.departmentOf(user),
                boardAccessPolicy.seesAllDepartments(user),
                departmentFilter,
                search ? BoardAccessPolicy.likePattern(word) : null,
                BoardType.NOTICE,
                BoardType.DEPARTMENT,
                authorWord.isEmpty() || authorWord.length() > MAX_KEYWORD_LENGTH ? null : BoardAccessPolicy.likePattern(authorWord),
                tagWord,
                pageable);

        List<BoardResponse> responses = boardPage.getContent().stream()
                .map(board -> {
                    Long fileCount = boardFileRepository.countByBoard_BoardIdAndDeletedFalse(board.getBoardId());
                    return toResponse(board, fileCount);
                })
                .collect(Collectors.toList());

        return new BoardListResponse(boardPage.getTotalElements(), responses);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BoardResponse updateBoard(Long boardId, Long userId, BoardUpdateRequest request) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        BoardEntity board = lockReadableBoard(boardId, user);

        BoardPermissionStrategy strategy = findStrategy(board.getBoardType());
        if (!strategy.canUpdate(board, user)) {
            throw new ForbiddenException("게시판을 수정할 권한이 없습니다.");
        }

        board.update(request.getTitle(), request.getContent());

        boardHashtagRepository.findByBoard_BoardId(boardId).forEach(boardHashtagRepository::delete);

        if (request.getHashtags() != null && !request.getHashtags().isEmpty()) {
            List<Hashtag> hashtags = hashtagFactory.createFromStrings(request.getHashtags());
            for (Hashtag hashtag : hashtags) {
                BoardHashtagEntity boardHashtag = BoardHashtagEntity.builder()
                        .board(board)
                        .hashtag(hashtag)
                        .build();
                boardHashtagRepository.save(boardHashtag);
            }
        }

        Long fileCount = boardFileRepository.countByBoard_BoardIdAndDeletedFalse(boardId);
        return toResponse(board, fileCount);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteBoard(Long boardId, Long userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        BoardEntity board = lockReadableBoard(boardId, user);

        BoardPermissionStrategy strategy = findStrategy(board.getBoardType());
        if (!strategy.canDelete(board, user)) {
            throw new ForbiddenException("게시판을 삭제할 권한이 없습니다.");
        }

        board.delete();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void toggleLike(Long boardId, Long userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        BoardEntity board = lockReadableBoard(boardId, user);

        boardLikeRepository.findByBoard_BoardIdAndUser_Id(boardId, userId)
                .ifPresentOrElse(
                        like -> {
                            boardLikeRepository.delete(like);
                            board.decreaseLikeCount();
                        },
                        () -> {
                            com.sleekydz86.support.board.entity.BoardLikeEntity newLike = com.sleekydz86.support.board.entity.BoardLikeEntity.builder()
                                    .board(board)
                                    .user(user)
                                    .build();
                            boardLikeRepository.save(newLike);
                            board.increaseLikeCount();
                        }
                );

        boardRepository.save(board);
    }

    private List<String> getHashtags(Long boardId) {
        return boardHashtagRepository.findByBoard_BoardId(boardId).stream()
                .map(hashtag -> hashtag.getHashtag().getValue())
                .collect(Collectors.toList());
    }

    private BoardResponse toResponse(BoardEntity board, Long fileCount) {
        BoardCountResolver.Counts counts = boardCountResolver.of(board);
        return BoardResponse.from(board, getHashtags(board.getBoardId()), fileCount)
                .withCounts(counts.views(), counts.likes(), counts.comments());
    }

    private List<com.sleekydz86.support.board.dto.response.CommentResponse> getComments(BoardEntity board) {
        List<com.sleekydz86.support.board.entity.BoardCommentEntity> comments = boardAccessPolicy.isSharedNotice(board)
                ? sharedNoticeComments(board)
                : boardCommentRepository.findByBoard_BoardIdAndDeletedFalseOrderByCreatedAtAsc(board.getBoardId());
        
        return comments.stream()
                .filter(comment -> !comment.isReply())
                .map(comment -> {
                    List<com.sleekydz86.support.board.dto.response.CommentResponse> replies = comments.stream()
                            .filter(reply -> reply.isReply() && 
                                    reply.getParentComment() != null && 
                                    reply.getParentComment().getCommentId().equals(comment.getCommentId()))
                            .map(com.sleekydz86.support.board.dto.response.CommentResponse::from)
                            .collect(Collectors.toList());
                    return com.sleekydz86.support.board.dto.response.CommentResponse.from(comment, replies);
                })
                .collect(Collectors.toList());
    }

    public List<BoardViewerResponse> getBoardViewers(Long boardId, Long userId) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        BoardEntity board = loadReadableBoard(boardId, user);

        if (board.getBoardType() != BoardType.NOTICE) {
            throw new IllegalArgumentException("공지게시판만 조회자 목록을 볼 수 있습니다.");
        }

        if (!user.isAdmin() && !board.isWrittenBy(userId)) {
            throw new ForbiddenException("관리자 또는 작성자만 조회자 목록을 볼 수 있습니다.");
        }

        String institution = boardAccessPolicy.currentInstitution();
        List<BoardViewEntity> views = boardAccessPolicy.isSharedNotice(board)
                ? (institution == null ? List.of()
                        : boardViewRepository.findByBoard_BoardIdAndInttCdOrderByViewedAtDesc(boardId, institution))
                : boardViewRepository.findByBoard_BoardIdOrderByViewedAtDesc(boardId);
        return views.stream()
                .map(BoardViewerResponse::from)
                .collect(Collectors.toList());
    }

    public List<BoardResponse> getAlertNotices() {
        List<BoardEntity> alertBoards = boardRepository.findVisibleBoards(
                boardAccessPolicy.currentInstitution(),
                BoardType.NOTICE,
                null,
                false,
                null,
                null,
                BoardType.NOTICE,
                BoardType.DEPARTMENT,
                null,
                null,
                org.springframework.data.domain.PageRequest.of(0, 100,
                        Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "boardId")))
        ).getContent().stream()
                .filter(board -> board.getNoticeType() == NoticeType.ALERT)
                .limit(3)
                .collect(Collectors.toList());

        return alertBoards.stream()
                .map(board -> {
                    Long fileCount = boardFileRepository.countByBoard_BoardIdAndDeletedFalse(board.getBoardId());
                    return toResponse(board, fileCount);
                })
                .collect(Collectors.toList());
    }

    @Transactional
    public BoardFileResponse uploadFile(Long boardId, Long userId, MultipartFile file) throws IOException {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        BoardEntity board = loadReadableBoard(boardId, user);

        BoardPermissionStrategy strategy = findStrategy(board.getBoardType());
        if (!strategy.canUpdate(board, user)) {
            throw new ForbiddenException("파일을 업로드할 권한이 없습니다.");
        }

        String filePath = fileUploadService.uploadFile(file);

        BoardFileEntity boardFile = BoardFileEntity.builder()
                .board(board)
                .originalFilename(file.getOriginalFilename())
                .savedFilename(filePath.substring(filePath.lastIndexOf("/") + 1))
                .filePath(filePath)
                .fileSize(file.getSize())
                .contentType(file.getContentType())
                .build();

        BoardFileEntity saved = boardFileRepository.save(boardFile);
        return BoardFileResponse.from(saved);
    }

    @Transactional
    public void deleteFile(Long fileId, Long userId) {
        BoardFileEntity boardFile = boardFileRepository.findByFileId(fileId)
                .orElseThrow(() -> new NotFoundException("파일을 찾을 수 없습니다."));

        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        try {
            boardAccessPolicy.requireReadable(boardFile.getBoard(), user);
        } catch (NotFoundException e) {
            throw new NotFoundException("파일을 찾을 수 없습니다.");
        }

        BoardPermissionStrategy strategy = findStrategy(boardFile.getBoard().getBoardType());
        if (!strategy.canUpdate(boardFile.getBoard(), user)) {
            throw new ForbiddenException("파일을 삭제할 권한이 없습니다.");
        }

        try {
            fileStorageService.deleteFile(boardFile.getFilePath());
        } catch (IOException e) {
            throw new RuntimeException("파일 삭제 중 오류가 발생했습니다.", e);
        }

        boardFile.delete();
        boardFileRepository.save(boardFile);
    }

    public byte[] readFile(BoardFileEntity boardFile) throws IOException {
        return fileStorageService.readFile(boardFile.getFilePath());
    }

    public BoardFileEntity getReadableBoardFile(Long fileId, Long userId) {
        BoardFileEntity boardFile = boardFileRepository.findByFileId(fileId)
                .orElseThrow(() -> new NotFoundException("파일을 찾을 수 없습니다."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("사용자를 찾을 수 없습니다."));
        try {
            boardAccessPolicy.requireReadable(boardFile.getBoard(), user);
        } catch (NotFoundException e) {
            throw new NotFoundException("파일을 찾을 수 없습니다.");
        }
        if (Boolean.TRUE.equals(boardFile.getDeleted())) {
            throw new NotFoundException("파일을 찾을 수 없습니다.");
        }
        return boardFile;
    }

    private BoardEntity lockReadableBoard(Long boardId, UserEntity user) {
        BoardEntity board = boardRepository.lockByBoardId(boardId)
                .orElseThrow(() -> new NotFoundException(BoardAccessPolicy.NOT_FOUND_MESSAGE));
        return boardAccessPolicy.requireReadable(board, user);
    }

    private BoardEntity loadReadableBoard(Long boardId, UserEntity user) {
        BoardEntity board = boardRepository.findByBoardId(boardId)
                .orElseThrow(() -> new NotFoundException(BoardAccessPolicy.NOT_FOUND_MESSAGE));
        return boardAccessPolicy.requireReadable(board, user);
    }

    private List<BoardFileResponse> getFiles(Long boardId) {
        return boardFileRepository.findByBoard_BoardIdAndDeletedFalse(boardId).stream()
                .map(BoardFileResponse::from)
                .collect(Collectors.toList());
    }

    private BoardPermissionStrategy findStrategy(BoardType boardType) {
        return permissionStrategies.stream()
                .filter(strategy -> strategy.supports(boardType))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("지원하지 않는 게시판 타입입니다: " + boardType));
    }

    private List<com.sleekydz86.support.board.entity.BoardCommentEntity> sharedNoticeComments(BoardEntity board) {
        String institution = boardAccessPolicy.currentInstitution();
        if (institution == null) {
            return List.of();
        }
        return boardCommentRepository.findByBoard_BoardIdAndInttCdAndDeletedFalseOrderByCreatedAtAsc(
                board.getBoardId(), institution);
    }
}
