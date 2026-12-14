package com.sleekydz86.emrclinical.prescription.dur.repository;

import com.sleekydz86.emrclinical.prescription.dur.entity.DrugCodeMappingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface DrugCodeMappingRepository extends JpaRepository<DrugCodeMappingEntity, Long> {

    @Query("select m from DrugCodeMappingEntity m where m.itemSeq in :itemSeqs")
    List<DrugCodeMappingEntity> findByItemSeqs(@Param("itemSeqs") Collection<String> itemSeqs);
}
