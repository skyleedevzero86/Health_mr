package com.sleekydz86.domain.favorite.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.favorite.entity.SharedFavoriteEntity;
import com.sleekydz86.domain.user.type.RoleType;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface SharedFavoriteRepository extends BaseRepository<SharedFavoriteEntity, Long> {

    List<SharedFavoriteEntity> findByInttCdOrderByFavoriteId(String inttCd);

    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT IGNORE INTO shared_favorite (intt_cd, role_type, menu_key, created_date, last_modified_date) "
            + "VALUES (:inttCd, :roleType, :menuKey, :now, :now)", nativeQuery = true)
    int insertIfAbsent(@Param("inttCd") String inttCd, @Param("roleType") String roleType,
            @Param("menuKey") String menuKey, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM SharedFavorite f WHERE f.inttCd = :inttCd AND f.menuKey = :menuKey AND f.roleType NOT IN :keep")
    int deleteOtherRoles(@Param("inttCd") String inttCd, @Param("menuKey") String menuKey, @Param("keep") Collection<RoleType> keep);

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM SharedFavorite f WHERE f.inttCd = :inttCd AND f.menuKey = :menuKey")
    int deleteByMenuKey(@Param("inttCd") String inttCd, @Param("menuKey") String menuKey);
}
