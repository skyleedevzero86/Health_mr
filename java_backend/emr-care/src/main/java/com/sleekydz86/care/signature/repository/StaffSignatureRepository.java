package com.sleekydz86.care.signature.repository;

import com.sleekydz86.care.signature.entity.StaffSignatureEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StaffSignatureRepository extends JpaRepository<StaffSignatureEntity, Long> {

    Optional<StaffSignatureEntity> findByActiveOwner(String activeOwner);

    List<StaffSignatureEntity> findByUserIdAndActiveOwnerIsNotNull(Long userId);

    List<StaffSignatureEntity> findByInttCdAndUserIdOrderByVersionNoDesc(String inttCd, Long userId);
}
