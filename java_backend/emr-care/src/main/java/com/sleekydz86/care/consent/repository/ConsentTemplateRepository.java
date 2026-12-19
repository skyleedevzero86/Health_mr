package com.sleekydz86.care.consent.repository;

import com.sleekydz86.care.consent.entity.ConsentTemplateEntity;
import com.sleekydz86.care.consent.entity.ConsentTemplateStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ConsentTemplateRepository extends JpaRepository<ConsentTemplateEntity, Long> {

    Optional<ConsentTemplateEntity> findFirstByTemplateCodeOrderByVersionNoDesc(String templateCode);

    Optional<ConsentTemplateEntity> findFirstByTemplateCodeAndStatusOrderByVersionNoDesc(
            String templateCode, ConsentTemplateStatus status);

    List<ConsentTemplateEntity> findByTemplateCodeOrderByVersionNoDesc(String templateCode);

    List<ConsentTemplateEntity> findAllByOrderByTemplateCodeAscVersionNoDesc();

    boolean existsByTemplateCodeAndStatus(String templateCode, ConsentTemplateStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentTemplate t SET t.title = :title, t.bodyText = :bodyText, t.sectionsJson = :sections, "
            + "t.checksJson = :checks WHERE t.templateId = :id AND t.status = com.sleekydz86.care.consent.entity.ConsentTemplateStatus.DRAFT")
    int updateIfDraft(@Param("id") Long id, @Param("title") String title, @Param("bodyText") String bodyText,
                      @Param("sections") String sectionsJson, @Param("checks") String checksJson);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentTemplate t SET t.status = com.sleekydz86.care.consent.entity.ConsentTemplateStatus.PUBLISHED, "
            + "t.publishedAt = :now WHERE t.templateId = :id AND t.status = com.sleekydz86.care.consent.entity.ConsentTemplateStatus.DRAFT")
    int publishIfDraft(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentTemplate t SET t.status = com.sleekydz86.care.consent.entity.ConsentTemplateStatus.RETIRED, "
            + "t.retiredAt = :now WHERE t.templateId = :id AND t.status = com.sleekydz86.care.consent.entity.ConsentTemplateStatus.PUBLISHED")
    int retireIfPublished(@Param("id") Long id, @Param("now") LocalDateTime now);
}
