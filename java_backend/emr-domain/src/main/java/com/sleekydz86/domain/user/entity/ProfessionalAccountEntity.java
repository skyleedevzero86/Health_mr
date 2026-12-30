package com.sleekydz86.domain.user.entity;

import com.sleekydz86.domain.user.type.ProfessionalLinkStatus;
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

import java.time.LocalDateTime;

@Entity(name = "ProfessionalAccount")
@Table(name = "professional_account", uniqueConstraints =
        @UniqueConstraint(name = "uk_professional_account_active", columnNames = "active_user"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProfessionalAccountEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "link_id")
    private Long linkId;

    @Column(name = "intt_cd", nullable = false, length = 10, updatable = false)
    private String inttCd;

    @Column(name = "professional_id", nullable = false, updatable = false)
    private Long professionalId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "link_status", nullable = false, columnDefinition = "VARCHAR(12)")
    private ProfessionalLinkStatus linkStatus;

    @Column(name = "active_user")
    private Long activeUser;

    @Column(name = "requested_by", updatable = false)
    private Long requestedBy;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    @Column(name = "self_confirmed_at")
    private LocalDateTime selfConfirmedAt;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decide_reason", length = 200)
    private String decideReason;

    public static ProfessionalAccountEntity request(String inttCd, Long professionalId, Long userId, Long requestedBy) {
        ProfessionalAccountEntity link = new ProfessionalAccountEntity();
        link.inttCd = inttCd;
        link.professionalId = professionalId;
        link.userId = userId;
        link.linkStatus = ProfessionalLinkStatus.REQUESTED;
        link.activeUser = userId;
        link.requestedBy = requestedBy;
        link.requestedAt = LocalDateTime.now();
        return link;
    }

    public void confirm() {
        require(ProfessionalLinkStatus.REQUESTED);
        selfConfirmedAt = LocalDateTime.now();
    }

    public void approve(Long adminId) {
        require(ProfessionalLinkStatus.REQUESTED);
        if (selfConfirmedAt == null) {
            throw new IllegalStateException("본인이 아직 확인하지 않은 연결입니다.");
        }
        linkStatus = ProfessionalLinkStatus.APPROVED;
        decide(adminId, null);
    }

    public void close(Long actorId, String reason) {
        if (activeUser == null) {
            throw new IllegalStateException("이미 끝난 연결입니다.");
        }
        linkStatus = linkStatus == ProfessionalLinkStatus.REQUESTED ? ProfessionalLinkStatus.REJECTED : ProfessionalLinkStatus.ENDED;
        activeUser = null;
        decide(actorId, reason);
    }

    private void decide(Long actorId, String reason) {
        decidedBy = actorId;
        decidedAt = LocalDateTime.now();
        decideReason = reason;
    }

    private void require(ProfessionalLinkStatus expected) {
        if (linkStatus != expected) {
            throw new IllegalStateException("이미 처리한 연결입니다.");
        }
    }
}
