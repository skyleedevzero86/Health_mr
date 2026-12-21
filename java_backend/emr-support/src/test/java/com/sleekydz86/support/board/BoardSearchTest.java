package com.sleekydz86.support.board;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.repository.BoardFileRepository;
import com.sleekydz86.support.board.repository.BoardRepository;
import com.sleekydz86.support.board.service.BoardAccessPolicy;
import com.sleekydz86.support.board.service.BoardService;
import com.sleekydz86.support.board.strategy.DepartmentBoardPermissionStrategy;
import com.sleekydz86.support.board.strategy.GeneralBoardPermissionStrategy;
import com.sleekydz86.support.board.strategy.NoticeBoardPermissionStrategy;
import com.sleekydz86.support.board.type.BoardType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BoardSearchTest {

    @Mock BoardRepository boardRepository;
    @Mock UserRepository userRepository;
    @Mock BoardFileRepository boardFileRepository;
    @Mock com.sleekydz86.support.board.service.BoardCountResolver boardCountResolver;
    @Spy BoardAccessPolicy boardAccessPolicy = new BoardAccessPolicy(List.of(
            new GeneralBoardPermissionStrategy(),
            new NoticeBoardPermissionStrategy(),
            new DepartmentBoardPermissionStrategy()));
    @InjectMocks BoardService boardService;

    private final Pageable pageable = PageRequest.of(0, 20);

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(mock(UserEntity.class)));
        lenient().when(boardRepository.findVisibleBoards(any(), any(), any(), anyBoolean(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<BoardEntity>(List.of()));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private String capturedPattern() {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(boardRepository).findVisibleBoards(any(), any(), any(), anyBoolean(), any(), captor.capture(), any(), any(), any());
        return captor.getValue();
    }

    private Pageable capturedPageable() {
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(boardRepository).findVisibleBoards(any(), any(), any(), anyBoolean(), any(), any(), any(), any(), captor.capture());
        return captor.getValue();
    }

    @Test
    void 키워드가_있으면_앞뒤_공백을_빼고_제목_검색_조건을_넘긴다() {
        boardService.getBoards(BoardType.NOTICE, null, "  휴진  ", pageable, 1L);

        assertEquals("%휴진%", capturedPattern());
    }

    @Test
    void 키워드가_공백이면_검색_조건_없이_조회한다() {
        boardService.getBoards(BoardType.NOTICE, null, "   ", pageable, 1L);

        assertNull(capturedPattern());
    }

    @Test
    void 키워드는_백자까지만_사용한다() {
        boardService.getBoards(BoardType.GENERAL, null, "가".repeat(150), pageable, 1L);

        assertEquals("%" + "가".repeat(100) + "%", capturedPattern());
    }

    @Test
    void 이모지가_백번째에_걸려도_글자를_쪼개지_않는다() {
        boardService.getBoards(BoardType.GENERAL, null, "가".repeat(99) + "😀😀", pageable, 1L);

        String pattern = capturedPattern();
        String used = pattern.substring(1, pattern.length() - 1);
        assertEquals(100, used.codePointCount(0, used.length()));
        assertTrue(used.endsWith("😀"));
        assertFalse(Character.isHighSurrogate(used.charAt(used.length() - 1)));
    }

    @Test
    void 와일드카드_문자는_문자_그대로_찾도록_바꾼다() {
        boardService.getBoards(BoardType.GENERAL, null, "100%_A!", pageable, 1L);

        assertEquals("%100!%!_a!!%", capturedPattern());
    }

    @Test
    void 정렬이_없으면_작성일_내림차순과_글번호_내림차순을_함께_쓴다() {
        boardService.getBoards(BoardType.NOTICE, null, null, PageRequest.of(2, 20), 1L);

        Pageable used = capturedPageable();
        assertEquals(2, used.getPageNumber());
        assertEquals(20, used.getPageSize());
        assertEquals("createdAt: DESC,boardId: DESC", used.getSort().toString());
    }

    @Test
    void 요청한_정렬_뒤에_글번호를_덧붙여_동률에서도_순서가_고정된다() {
        boardService.getBoards(BoardType.NOTICE, null, null,
                PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "title")), 1L);

        assertEquals("title: ASC,boardId: DESC", capturedPageable().getSort().toString());
    }

    @Test
    void 목록_조회는_요청값이_아닌_인증된_현재_기관을_넘긴다() {
        boardService.getBoards(null, null, null, pageable, 1L);

        verify(boardRepository).findVisibleBoards(eq("T001"), any(), any(), eq(false), any(), any(),
                eq(BoardType.NOTICE), eq(BoardType.DEPARTMENT), any());
    }

    @Test
    void 현재_기관이_없으면_기관_조건으로_null을_넘겨_공통_공지만_남긴다() {
        TenantContext.clear();

        boardService.getBoards(null, null, null, pageable, 1L);

        verify(boardRepository).findVisibleBoards(eq(null), any(), any(), eq(false), any(), any(), any(), any(), any());
    }

    @Test
    void 삭제된_공지는_확인자_목록을_볼_수_없다() {
        BoardEntity deleted = mock(BoardEntity.class);
        when(deleted.getDeleted()).thenReturn(true);
        when(boardRepository.findByBoardId(9L)).thenReturn(Optional.of(deleted));

        assertThrows(NotFoundException.class, () -> boardService.getBoardViewers(9L, 1L));
    }

    @Test
    void 허용되지_않은_정렬_속성은_버리고_기본_정렬을_쓴다() {
        boardService.getBoards(BoardType.NOTICE, null, null,
                PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "author.password")), 1L);

        assertEquals("createdAt: DESC,boardId: DESC", capturedPageable().getSort().toString());
    }

    @Test
    void 허용된_정렬과_허용되지_않은_정렬이_섞이면_허용된_것만_남긴다() {
        boardService.getBoards(BoardType.NOTICE, null, null,
                PageRequest.of(0, 20, Sort.by(Sort.Order.desc("viewCount"), Sort.Order.asc("author.password"))), 1L);

        assertEquals("viewCount: DESC,boardId: DESC", capturedPageable().getSort().toString());
    }
}
