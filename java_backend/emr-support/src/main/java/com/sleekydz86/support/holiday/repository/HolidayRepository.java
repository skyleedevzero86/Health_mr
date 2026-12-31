package com.sleekydz86.support.holiday.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.holiday.entity.HolidayEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface HolidayRepository extends BaseRepository<HolidayEntity, Long> {

    @Query("SELECT h FROM HolidayEntity h WHERE h.holidayDate BETWEEN :start AND :end "
            + "AND (h.holidayNational = true OR h.inttCd = :institutionCode "
            + "OR (:admin = true AND h.inttCd IS NULL)) ORDER BY h.holidayDate, h.id")
    List<HolidayEntity> findVisible(@Param("institutionCode") String institutionCode, @Param("admin") boolean admin,
                                    @Param("start") LocalDate start, @Param("end") LocalDate end);

    boolean existsByHolidayDateAndHolidayNationalTrue(LocalDate holidayDate);

    boolean existsByHolidayDateAndHolidayNationalFalseAndInttCd(LocalDate holidayDate, String inttCd);
}

