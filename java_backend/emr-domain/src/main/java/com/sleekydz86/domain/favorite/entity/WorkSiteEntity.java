package com.sleekydz86.domain.favorite.entity;

import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.domain.user.type.RoleType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

@Entity(name = "WorkSite")
@Table(name = "work_site")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkSiteEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "site_id", nullable = false)
    private Long siteId;

    @Column(name = "site_name", nullable = false, length = 50)
    private String name;

    @Column(name = "site_url", nullable = false, length = 500)
    private String url;

    @ElementCollection
    @CollectionTable(name = "work_site_role", joinColumns = @JoinColumn(name = "site_id", nullable = false))
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "role_type", nullable = false, length = 20)
    private Set<RoleType> roles = new HashSet<>();

    public WorkSiteEntity(String institution, String name, String url, Collection<RoleType> roles) {
        this.inttCd = institution;
        change(name, url, roles);
    }

    public void change(String name, String url, Collection<RoleType> roles) {
        this.name = name;
        this.url = url;
        this.roles.retainAll(roles);
        this.roles.addAll(roles);
    }
}
