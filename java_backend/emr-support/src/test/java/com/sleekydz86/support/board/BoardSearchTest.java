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
import org.junit.jupiter.api.DisplayName;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        lenient().when(boardRepository.findVisibleBoards(any(), any(), any(), anyBoolean(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<BoardEntity>(List.of()));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private String capturedPattern() {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(boardRepository).findVisibleBoards(any(), any(), any(), anyBoolean(), any(), captor.capture(), any(), any(), any(), any(), any());
        return captor.getValue();
    }

    private Pageable capturedPageable() {
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(boardRepository).findVisibleBoards(any(), any(), any(), anyBoolean(), any(), any(), any(), any(), any(), any(), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("작성자와 분류는 앞뒤 공백을 빼고 넘기며 빈 값은 조건에서 뺀다")
    void passesAuthorAndTagConditions() {
        // given
        ArgumentCaptor<String> author = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> tag = ArgumentCaptor.forClass(String.class);

        // when
        boardService.getBoards(BoardType.NOTICE, null, null, "  김  ", "   ", pageable, 1L);

        // then
        verify(boardRepository).findVisibleBoards(any(), any(), any(), anyBoolean(), any(), any(), any(), any(),
                author.capture(), tag.capture(), any());
        assertEquals("%김%", author.getValue());
        org.junit.jupiter.api.Assertions.assertNull(tag.getValue());
    }

    @Test
    @DisplayName("키워드가 있으면 앞뒤 공백을 빼고 제목 검색 조건을 넘긴다")
    void trimsKeywordAndPassesTitleSearchPattern() {
        // given
        String keyword = "  휴진  ";

        // when
        boardService.getBoards(BoardType.NOTICE, null, keyword, pageable, 1L);

        // then
        assertEquals("%휴진%", capturedPattern());
    }

    @Test
    @DisplayName("키워드가 공백이면 검색 조건 없이 조회한다")
    void searchesWithoutPatternWhenKeywordIsBlank() {
        // given
        String keyword = "   ";

        // when
        boardService.getBoards(BoardType.NOTICE, null, keyword, pageable, 1L);

        // then
        assertNull(capturedPattern());
    }

    @Test
    @DisplayName("키워드는 백 자까지만 사용한다")
    void limitsKeywordToHundredCharacters() {
        // given
        String keyword = "가".repeat(150);

        // when
        boardService.getBoards(BoardType.GENERAL, null, keyword, pageable, 1L);

        // then
        assertEquals("%" + "가".repeat(100) + "%", capturedPattern());
    }

    @Test
    @DisplayName("이모지가 백 번째에 걸려도 글자를 쪼개지 않는다")
    void doesNotSplitEmojiAtKeywordLimit() {
        // given
        String keyword = "가".repeat(99) + "😀😀";

        // when
        boardService.getBoards(BoardType.GENERAL, null, keyword, pageable, 1L);

        // then
        String pattern = capturedPattern();
        String used = pattern.substring(1, pattern.length() - 1);
        assertEquals(100, used.codePointCount(0, used.length()));
        assertTrue(used.endsWith("😀"));
        assertFalse(Character.isHighSurrogate(used.charAt(used.length() - 1)));
    }

    @Test
    @DisplayName("와일드카드 문자는 문자 그대로 찾도록 바꾼다")
    void escapesWildcardCharactersInKeyword() {
        // given
        String keyword = "100%_A!";

        // when
        boardService.getBoards(BoardType.GENERAL, null, keyword, pageable, 1L);

        // then
        assertEquals("%100!%!_a!!%", capturedPattern());
    }

    @Test
    @DisplayName("정렬이 없으면 작성일 내림차순과 글번호 내림차순을 함께 쓴다")
    void usesCreatedAtAndBoardIdDescendingWhenNoSortGiven() {
        // given
        Pageable requested = PageRequest.of(2, 20);

        // when
        boardService.getBoards(BoardType.NOTICE, null, null, requested, 1L);

        // then
        Pageable used = capturedPageable();
        assertEquals(2, used.getPageNumber());
        assertEquals(20, used.getPageSize());
        assertEquals("createdAt: DESC,boardId: DESC", used.getSort().toString());
    }

    @Test
    @DisplayName("요청한 정렬 뒤에 글번호를 덧붙여 동률에서도 순서가 고정된다")
    void appendsBoardIdAfterRequestedSortForStableOrder() {
        // given
        Pageable requested = PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "title"));

        // when
        boardService.getBoards(BoardType.NOTICE, null, null, requested, 1L);

        // then
        assertEquals("title: ASC,boardId: DESC", capturedPageable().getSort().toString());
    }

    @Test
    @DisplayName("목록 조회는 요청값이 아닌 인증된 현재 기관을 넘긴다")
    void passesAuthenticatedCurrentInstitutionToRepository() {
        // given
        BoardType noRequestedType = null;

        // when
        boardService.getBoards(noRequestedType, null, null, pageable, 1L);

        // then
        verify(boardRepository).findVisibleBoards(eq("T001"), any(), any(), eq(false), any(), any(),
                eq(BoardType.NOTICE), eq(BoardType.DEPARTMENT), any(), any(), any());
    }

    @Test
    @DisplayName("현재 기관이 없으면 기관 조건으로 null을 넘겨 공통 공지만 남긴다")
    void passesNullInstitutionWhenNoCurrentInstitution() {
        // given
        TenantContext.clear();

        // when
        boardService.getBoards(null, null, null, pageable, 1L);

        // then
        verify(boardRepository).findVisibleBoards(eq(null), any(), any(), eq(false), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("삭제된 공지는 확인자 목록을 볼 수 없다")
    void deletedNoticeViewersAreNotFound() {
        // given
        BoardEntity deleted = mock(BoardEntity.class);
        when(deleted.getDeleted()).thenReturn(true);
        when(boardRepository.findByBoardId(9L)).thenReturn(Optional.of(deleted));

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> boardService.getBoardViewers(9L, 1L));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("허용되지 않은 정렬 속성은 버리고 기본 정렬을 쓴다")
    void dropsDisallowedSortPropertyAndUsesDefaultSort() {
        // given
        Pageable requested = PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "author.password"));

        // when
        boardService.getBoards(BoardType.NOTICE, null, null, requested, 1L);

        // then
        assertEquals("createdAt: DESC,boardId: DESC", capturedPageable().getSort().toString());
    }

    @Test
    @DisplayName("허용된 정렬과 허용되지 않은 정렬이 섞이면 허용된 것만 남긴다")
    void keepsOnlyAllowedSortPropertiesWhenMixed() {
        // given
        Pageable requested = PageRequest.of(0, 20,
                Sort.by(Sort.Order.desc("viewCount"), Sort.Order.asc("author.password")));

        // when
        boardService.getBoards(BoardType.NOTICE, null, null, requested, 1L);

        // then
        assertEquals("viewCount: DESC,boardId: DESC", capturedPageable().getSort().toString());
    }
}
