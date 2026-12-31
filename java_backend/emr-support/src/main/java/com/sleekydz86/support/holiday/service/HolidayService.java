package com.sleekydz86.support.holiday.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.support.holiday.dto.HolidayRequest;
import com.sleekydz86.support.holiday.dto.HolidayResponse;
import com.sleekydz86.support.holiday.entity.HolidayEntity;
import com.sleekydz86.support.holiday.repository.HolidayRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class HolidayService {

    private static final String NOT_FOUND = "휴일 정보를 찾을 수 없습니다.";
    private static final String COMMON = "공통";
    private static final String UNKNOWN = "병원 미지정";

    private final HolidayRepository holidayRepository;
    private final InstitutionService institutionService;

    @Transactional
    public HolidayResponse registerHoliday(HolidayRequest req) {
        boolean national = Boolean.TRUE.equals(req.getHolidayNational());
        String institutionCode = national ? null : TenantContext.requireTenantId();
        if (national) {
            requireAdmin();
        }
        HolidayEntity entity = HolidayEntity.builder()
                .holidayDate(req.getHolidayDate())
                .holidayNational(req.getHolidayNational())
                .holidayReason(req.getHolidayReason())
                .institutionCode(institutionCode)
                .build();
        requireFreeDate(national, institutionCode, req.getHolidayDate());
        return toDto(holidayRepository.save(entity));
    }

    @Transactional
    public HolidayResponse updateHoliday(Long id, HolidayRequest req) {
        HolidayEntity holiday = requireManageable(id);
        if (req.getHolidayNational() != null && req.getHolidayNational() != holiday.isNational()) {
            throw new BusinessException("공휴일과 병원 휴진은 서로 바꿀 수 없습니다. 지우고 다시 등록해 주세요.");
        }
        if (req.getHolidayDate() != null && !req.getHolidayDate().equals(holiday.getHolidayDate())) {
            requireFreeDate(holiday.isNational(), holiday.getInttCd(), req.getHolidayDate());
        }
        holiday.change(req.getHolidayDate(), req.getHolidayReason());
        return toDto(holiday);
    }

    @Transactional
    public void deleteHoliday(Long id) {
        holidayRepository.delete(requireManageable(id));
    }

    @Transactional(readOnly = true)
    public List<HolidayResponse> listByPeriod(String period, String number) {
        if ("day".equals(period) && number.length() == 8) {
            LocalDate date = date(number.substring(0, 4), number.substring(4, 6), number.substring(6, 8));
            return visible(date, date);
        }
        if ("year".equals(period) && number.length() == 4) {
            return visible(date(number, "1", "1"), date(number, "12", "31"));
        }
        return List.of();
    }

    private List<HolidayResponse> visible(LocalDate start, LocalDate end) {
        String institutionCode = TenantContext.isAdmin() ? TenantContext.getTenantId() : TenantContext.requireTenantId();
        String institutionName = institutionService.findNameByCode(institutionCode);
        return holidayRepository.findVisible(institutionCode, TenantContext.isAdmin(), start, end).stream()
                .map(holiday -> toDto(holiday, institutionName))
                .toList();
    }

    private HolidayEntity requireManageable(Long id) {
        HolidayEntity holiday = holidayRepository.findById(id).orElseThrow(() -> new NotFoundException(NOT_FOUND));
        if (holiday.isNational()) {
            requireAdmin();
            return holiday;
        }
        if (holiday.getInttCd() == null && TenantContext.isAdmin()) {
            return holiday;
        }
        return TenantGuard.requireOwned(holiday, NOT_FOUND);
    }

    private void requireFreeDate(boolean national, String institutionCode, LocalDate date) {
        boolean taken = national
                ? holidayRepository.existsByHolidayDateAndHolidayNationalTrue(date)
                : holidayRepository.existsByHolidayDateAndHolidayNationalFalseAndInttCd(date, institutionCode);
        if (taken) {
            throw new DuplicateException(national ? "이미 등록된 공휴일입니다." : "이미 등록된 병원 휴진일입니다.");
        }
    }

    private static void requireAdmin() {
        if (!TenantContext.isAdmin()) {
            throw new ForbiddenException("공휴일은 모든 병원이 함께 쓰므로 관리자만 바꿀 수 있습니다.");
        }
    }

    private static LocalDate date(String year, String month, String day) {
        try {
            return LocalDate.of(Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day));
        } catch (NumberFormatException | DateTimeException e) {
            throw new BusinessException("날짜 형식이 올바르지 않습니다.");
        }
    }

    private HolidayResponse toDto(HolidayEntity holiday) {
        return toDto(holiday, holiday.isNational() ? null : institutionService.findNameByCode(holiday.getInttCd()));
    }

    private static HolidayResponse toDto(HolidayEntity holiday, String institutionName) {
        String owner = holiday.isNational() ? COMMON : holiday.getInttCd() == null ? UNKNOWN : institutionName;
        return new HolidayResponse(holiday.getId(), holiday.getHolidayDate(), holiday.getHolidayNational(),
                holiday.getHolidayReason(), owner);
    }
}
