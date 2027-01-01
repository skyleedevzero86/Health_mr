package com.sleekydz86.support.board.service;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.support.board.dto.response.BoardStatisticsResponse;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.repository.BoardCommentRepository;
import com.sleekydz86.support.board.repository.BoardLikeRepository;
import com.sleekydz86.support.board.repository.BoardRepository;
import com.sleekydz86.support.board.repository.BoardViewRepository;
import com.sleekydz86.support.board.type.BoardType;
import com.sleekydz86.support.board.type.NoticeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardStatisticsService {

    private final BoardRepository boardRepository;
    private final BoardViewRepository boardViewRepository;
    private final BoardLikeRepository boardLikeRepository;
    private final BoardCommentRepository boardCommentRepository;
    private final UserRepository userRepository;
    private final com.sleekydz86.support.board.service.BoardAccessPolicy boardAccessPolicy;
    private final BoardCountResolver boardCountResolver;
    private final OperationPermissionGate permissions;

    private List<BoardEntity> visibleBoards(Long viewerId) {
        UserEntity viewer = userRepository.findById(viewerId)
                .orElseThrow(() -> new com.sleekydz86.core.common.exception.custom.NotFoundException("사용자를 찾을 수 없습니다."));
        return boardRepository.findVisibleBoards(
                boardAccessPolicy.currentInstitution(),
                null,
                boardAccessPolicy.departmentOf(viewer),
                boardAccessPolicy.seesAllDepartments(viewer),
                null,
                null,
                BoardType.NOTICE,
                BoardType.DEPARTMENT, null, null,
                org.springframework.data.domain.Pageable.unpaged()
        ).getContent();
    }

    public BoardStatisticsResponse getDailyStatistics(LocalDate date, Long viewerId) {
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = DayEnd.of(date);

        List<BoardEntity> boards = visibleBoards(viewerId).stream()
                .filter(board -> !board.getCreatedAt().isBefore(start) && !board.getCreatedAt().isAfter(end))
                .collect(Collectors.toList());

        return buildStatisticsResponse(boards, date, null, null, null);
    }

    public BoardStatisticsResponse getWeeklyStatistics(LocalDate startDate, LocalDate endDate, Long viewerId) {
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = DayEnd.of(endDate);

        List<BoardEntity> boards = visibleBoards(viewerId).stream()
                .filter(board -> !board.getCreatedAt().isBefore(start) && !board.getCreatedAt().isAfter(end))
                .collect(Collectors.toList());

        return buildStatisticsResponse(boards, null, startDate, endDate, null);
    }

    public BoardStatisticsResponse getMonthlyStatistics(int year, int month, Long viewerId) {
        LocalDate startDate = LocalDate.of(year, month, 1);
        LocalDate endDate = startDate.withDayOfMonth(startDate.lengthOfMonth());
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = DayEnd.of(endDate);

        List<BoardEntity> boards = visibleBoards(viewerId).stream()
                .filter(board -> !board.getCreatedAt().isBefore(start) && !board.getCreatedAt().isAfter(end))
                .collect(Collectors.toList());

        return buildStatisticsResponse(boards, null, startDate, endDate, null);
    }

    public BoardStatisticsResponse getUserStatistics(Long userId, LocalDate startDate, LocalDate endDate) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("사용자를 찾을 수 없습니다."));

        LocalDateTime start = startDate != null ? startDate.atStartOfDay() : LocalDateTime.now().minusMonths(1);
        LocalDateTime end = endDate != null ? DayEnd.of(endDate) : LocalDateTime.now();

        List<BoardEntity> boards = visibleBoards(userId).stream()
                .filter(board -> board.isWrittenBy(userId))
                .filter(board -> !board.getCreatedAt().isBefore(start) && !board.getCreatedAt().isAfter(end))
                .collect(Collectors.toList());

        return buildStatisticsResponse(boards, null, 
                startDate != null ? startDate : start.toLocalDate(),
                endDate != null ? endDate : end.toLocalDate(),
                userId);
    }

    public BoardStatisticsResponse getAdminStatistics(LocalDate startDate, LocalDate endDate, Long viewerId) {
        permissions.require(viewerId, OperationPermission.STATISTICS_VIEW);

        LocalDateTime start = startDate != null ? startDate.atStartOfDay() : LocalDateTime.now().minusMonths(1);
        LocalDateTime end = endDate != null ? DayEnd.of(endDate) : LocalDateTime.now();

        List<BoardEntity> boards = visibleBoards(viewerId).stream()
                .filter(board -> !board.getCreatedAt().isBefore(start) && !board.getCreatedAt().isAfter(end))
                .collect(Collectors.toList());

        return buildStatisticsResponse(boards, null, 
                startDate != null ? startDate : start.toLocalDate(),
                endDate != null ? endDate : end.toLocalDate(),
                null);
    }

    private BoardStatisticsResponse buildStatisticsResponse(
            List<BoardEntity> boards, LocalDate date, LocalDate startDate, LocalDate endDate, Long userId) {

        long totalBoards = boards.size();
        Map<Long, BoardCountResolver.Counts> counts = new HashMap<>();
        for (BoardEntity board : boards) {
            counts.put(board.getBoardId(), boardCountResolver.of(board));
        }
        long totalViews = counts.values().stream().mapToLong(BoardCountResolver.Counts::views).sum();
        long totalLikes = counts.values().stream().mapToLong(BoardCountResolver.Counts::likes).sum();
        long totalComments = counts.values().stream().mapToLong(BoardCountResolver.Counts::comments).sum();

        Map<BoardType, Long> boardTypeStats = boards.stream()
                .filter(board -> board.getBoardType() != null)
                .collect(Collectors.groupingBy(BoardEntity::getBoardType, Collectors.counting()));

        Map<NoticeType, Long> noticeTypeStats = boards.stream()
                .filter(board -> board.getBoardType() == BoardType.NOTICE && board.getNoticeType() != null)
                .collect(Collectors.groupingBy(BoardEntity::getNoticeType, Collectors.counting()));

        long avgViews = totalBoards > 0 ? totalViews / totalBoards : 0;
        long avgLikes = totalBoards > 0 ? totalLikes / totalBoards : 0;
        long avgComments = totalBoards > 0 ? totalComments / totalBoards : 0;

        BoardEntity mostViewed = boards.stream()
                .max((a, b) -> Long.compare(counts.get(a.getBoardId()).views(), counts.get(b.getBoardId()).views()))
                .orElse(null);

        BoardEntity mostLiked = boards.stream()
                .max((a, b) -> Long.compare(counts.get(a.getBoardId()).likes(), counts.get(b.getBoardId()).likes()))
                .orElse(null);

        String userName = null;
        if (userId != null) {
            UserEntity user = userRepository.findById(userId).orElse(null);
            userName = user != null ? user.getName() : null;
        }

        return BoardStatisticsResponse.builder()
                .date(date)
                .startDate(startDate)
                .endDate(endDate)
                .userId(userId)
                .userName(userName)
                .totalBoards(totalBoards)
                .totalViews(totalViews)
                .totalLikes(totalLikes)
                .totalComments(totalComments)
                .boardTypeStatistics(boardTypeStats)
                .noticeTypeStatistics(noticeTypeStats)
                .averageViewsPerBoard(avgViews)
                .averageLikesPerBoard(avgLikes)
                .averageCommentsPerBoard(avgComments)
                .mostViewedBoardId(mostViewed != null ? mostViewed.getBoardId() : null)
                .mostViewedBoardTitle(mostViewed != null ? mostViewed.getTitle() : null)
                .mostLikedBoardId(mostLiked != null ? mostLiked.getBoardId() : null)
                .mostLikedBoardTitle(mostLiked != null ? mostLiked.getTitle() : null)
                .build();
    }
}

