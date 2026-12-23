package com.sleekydz86.domain.favorite.entity;

import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.domain.user.type.RoleType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity(name = "SharedFavorite")
@Table(name = "shared_favorite", uniqueConstraints = @UniqueConstraint(
        name = "uk_shared_favorite_menu", columnNames = {"intt_cd", "role_type", "menu_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SharedFavoriteEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "favorite_id", nullable = false)
    private Long favoriteId;

    @Column(name = "menu_key", nullable = false, length = 50)
    private String menuKey;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "role_type", nullable = false, length = 20)
    private RoleType roleType;
}
