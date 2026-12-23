package com.sleekydz86.support.board.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.type.BoardType;
import com.sleekydz86.support.board.type.NoticeType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface BoardRepository extends BaseRepository<BoardEntity, Long> {

    Optional<BoardEntity> findByBoardId(Long boardId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Board b where b.boardId = :boardId")
    Optional<BoardEntity> lockByBoardId(@Param("boardId") Long boardId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Board b set b.viewCount = b.viewCount + 1 where b.boardId = :boardId and b.deleted = false")
    int increaseViewCount(@Param("boardId") Long boardId);

    @Query("""
            select b from Board b left join b.department d
            where b.deleted = false
              and ((:institution is not null and b.inttCd = :institution)
                   or (b.inttCd is null and b.boardType = :noticeType))
              and (:boardType is null or b.boardType = :boardType)
              and (b.endDate is null or b.endDate >= current_date or :allDepartments = true)
              and (b.boardType <> :departmentType or :allDepartments = true or d.id = :userDepartmentId)
              and (:departmentFilter is null or d.id = :departmentFilter)
              and (:pattern is null or lower(b.title) like :pattern escape '!' or lower(b.content) like :pattern escape '!')
              and (:authorPattern is null or lower(b.author.name) like :authorPattern escape '!')
              and (:tag is null or exists (select h.hashtagId from BoardHashtag h where h.board = b and h.hashtag.value = :tag))
            """)
    Page<BoardEntity> findVisibleBoards(
            @Param("institution") String institution,
            @Param("boardType") BoardType boardType,
            @Param("userDepartmentId") Long userDepartmentId,
            @Param("allDepartments") boolean allDepartments,
            @Param("departmentFilter") Long departmentFilter,
            @Param("pattern") String pattern,
            @Param("noticeType") BoardType noticeType,
            @Param("departmentType") BoardType departmentType,
            @Param("authorPattern") String authorPattern,
            @Param("tag") String tag,
            Pageable pageable);





}

