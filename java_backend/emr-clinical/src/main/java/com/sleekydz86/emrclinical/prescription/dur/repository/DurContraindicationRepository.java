package com.sleekydz86.emrclinical.prescription.dur.repository;

import com.sleekydz86.emrclinical.prescription.dur.entity.DurContraindicationEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface DurContraindicationRepository extends JpaRepository<DurContraindicationEntity, Long> {

    @Query("select d from DurContraindicationEntity d "
            + "where d.productCodeA in :productCodes and d.productCodeB in :productCodes")
    List<DurContraindicationEntity> findPairsAmong(@Param("productCodes") Collection<String> productCodes);

    @Query("select d from DurContraindicationEntity d where d.productCodeA = :word or d.productCodeB = :word "
            + "or d.productNameA like concat('%', :pattern, '%') escape '!' "
            + "or d.productNameB like concat('%', :pattern, '%') escape '!' order by d.id")
    Slice<DurContraindicationEntity> search(@Param("word") String word, @Param("pattern") String pattern, Pageable pageable);

    boolean existsByIdGreaterThan(Long id);
}
