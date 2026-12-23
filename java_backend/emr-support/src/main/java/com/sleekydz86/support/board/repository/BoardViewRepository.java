package com.sleekydz86.support.board.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.board.entity.BoardViewEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface BoardViewRepository extends BaseRepository<BoardViewEntity, Long> {

    Optional<BoardViewEntity> findByViewId(Long viewId);

    Optional<BoardViewEntity> findByBoard_BoardIdAndUser_Id(Long boardId, Long userId);

    List<BoardViewEntity> findByBoard_BoardIdOrderByViewedAtDesc(Long boardId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from #{#entityName} v where v.board.boardId = :boardId and v.user.id = :userId")
    Optional<BoardViewEntity> lockByBoardAndUser(@Param("boardId") Long boardId, @Param("userId") Long userId);

    List<BoardViewEntity> findByBoard_BoardIdAndInttCdOrderByViewedAtDesc(Long boardId, String inttCd);

    long countByBoard_BoardIdAndInttCd(Long boardId, String inttCd);
}

