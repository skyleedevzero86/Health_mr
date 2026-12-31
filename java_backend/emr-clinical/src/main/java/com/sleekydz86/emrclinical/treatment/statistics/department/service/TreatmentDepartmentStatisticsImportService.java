package com.sleekydz86.emrclinical.treatment.statistics.department.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.file.KoreanText;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.service.StatisticsCacheVersion;
import com.sleekydz86.emrclinical.treatment.statistics.department.entity.TreatmentDepartmentStatisticsEntity;
import com.sleekydz86.emrclinical.treatment.statistics.department.repository.TreatmentDepartmentStatisticsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class TreatmentDepartmentStatisticsImportService {

    private static final List<String> YEAR_TITLES = List.of("진료년도", "연도");
    private static final List<String> REGION_TITLES = List.of("시도");
    private static final List<String> DEPARTMENT_TITLES = List.of("진료과목");
    private static final List<String> PATIENT_TITLES = List.of("환자수");
    private static final List<String> TREATMENT_TITLES = List.of("진료건수", "명세서청구건수");
    private static final List<String> FEE_TITLES = List.of("요양급여비용총액(선별포함)", "요양급여비용총액", "진료비");
    private static final List<String> BENEFIT_FEE_TITLES = List.of("보험자부담금(선별포함)", "보험자부담금", "급여비");

    private final TreatmentDepartmentStatisticsRepository statisticsRepository;
    private final RegionCodeExtractor regionCodeExtractor;
    private final StatisticsCacheVersion cacheVersion;

    @Transactional
    public void importFromCsv(String csvFilePath) {
        try {
            List<TreatmentDepartmentStatisticsEntity> statistics = parseCsvFile(csvFilePath);
            if (statistics.isEmpty()) {
                throw new BusinessException("파일에 넣을 통계가 없어 기존 자료를 그대로 둡니다.");
            }

            Set<String> years = statistics.stream()
                    .map(TreatmentDepartmentStatisticsEntity::getStatisticsYear).collect(Collectors.toSet());
            List<Long> replaced = statisticsRepository.findByStatisticsYearIn(years).stream()
                    .map(TreatmentDepartmentStatisticsEntity::getStatisticsId).toList();
            if (!replaced.isEmpty()) {
                statisticsRepository.deleteAllByIdInBatch(replaced);
            }
            statisticsRepository.saveAll(statistics);
            cacheVersion.renewAfterCommit(TreatmentDepartmentStatisticsService.CACHE_PREFIX);

            log.info("진료과목별 통계 데이터 임포트 완료: {}건", statistics.size());
        } catch (Exception e) {
            log.error("CSV 파일 임포트 실패", e);
            throw new RuntimeException("CSV 파일 임포트 실패: " + e.getMessage());
        }
    }

    private List<TreatmentDepartmentStatisticsEntity> parseCsvFile(String csvFilePath) {
        Map<List<String>, TreatmentDepartmentStatisticsEntity> statistics = new LinkedHashMap<>();

        try (BufferedReader br = createBufferedReader(csvFilePath)) {
            String title = br.readLine();
            if (title == null) {
                return List.of();
            }
            List<String> titles = Arrays.stream(parseCsvLine(title)).map(String::trim).toList();
            int yearAt = position(titles, YEAR_TITLES);
            int regionAt = position(titles, REGION_TITLES);
            int departmentAt = position(titles, DEPARTMENT_TITLES);
            int patientAt = position(titles, PATIENT_TITLES);
            int treatmentAt = position(titles, TREATMENT_TITLES);
            int feeAt = position(titles, FEE_TITLES);
            int benefitFeeAt = position(titles, BENEFIT_FEE_TITLES);
            int[] places = {yearAt, regionAt, departmentAt, patientAt, treatmentAt, feeAt, benefitFeeAt};
            if (Arrays.stream(places).anyMatch(at -> at < 0)) {
                throw new BusinessException("제목 줄에서 연도와 시도와 진료과목과 환자수와 건수와 진료비 칸을 찾지 못해 기존 자료를 그대로 둡니다.");
            }
            int lastPlace = Arrays.stream(places).max().orElseThrow();

            String line;
            while ((line = br.readLine()) != null) {
                String[] columns = parseCsvLine(line);
                if (columns.length <= lastPlace || !columns[yearAt].trim().matches("\\d{4}")) {
                    continue;
                }
                String regionName = columns[regionAt].trim();
                TreatmentDepartmentStatisticsEntity row = TreatmentDepartmentStatisticsEntity.builder()
                        .statisticsYear(columns[yearAt].trim())
                        .regionCode(regionCodeExtractor.extractRegionCode(regionName))
                        .regionName(regionName)
                        .departmentName(columns[departmentAt].trim())
                        .patientCount(parseLong(columns[patientAt].trim()))
                        .treatmentCount(parseLong(columns[treatmentAt].trim()))
                        .medicalFee(parseLong(columns[feeAt].trim()))
                        .benefitFee(parseLong(columns[benefitFeeAt].trim()))
                        .dataSource("건강보험심사평가원")
                        .dataDate(LocalDate.now())
                        .build();
                statistics.merge(List.of(row.getStatisticsYear(), regionName, row.getDepartmentName()), row,
                        TreatmentDepartmentStatisticsImportService::sum);
            }
        } catch (IOException e) {
            throw new RuntimeException("CSV 파일 읽기 실패", e);
        }

        return List.copyOf(statistics.values());
    }

    private static TreatmentDepartmentStatisticsEntity sum(TreatmentDepartmentStatisticsEntity first,
                                                           TreatmentDepartmentStatisticsEntity second) {
        return TreatmentDepartmentStatisticsEntity.builder()
                .statisticsYear(first.getStatisticsYear())
                .regionCode(first.getRegionCode())
                .regionName(first.getRegionName())
                .departmentName(first.getDepartmentName())
                .patientCount(first.getPatientCount() + second.getPatientCount())
                .treatmentCount(first.getTreatmentCount() + second.getTreatmentCount())
                .medicalFee(first.getMedicalFee() + second.getMedicalFee())
                .benefitFee(first.getBenefitFee() + second.getBenefitFee())
                .dataSource(first.getDataSource())
                .dataDate(first.getDataDate())
                .build();
    }

    private static int position(List<String> titles, List<String> names) {
        return names.stream().mapToInt(titles::indexOf).filter(at -> at >= 0).findFirst().orElse(-1);
    }

    private String[] parseCsvLine(String line) {
        List<String> columns = new ArrayList<>();
        StringBuilder currentColumn = new StringBuilder();
        boolean inQuotes = false;

        for (char c : line.toCharArray()) {
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                columns.add(currentColumn.toString());
                currentColumn = new StringBuilder();
            } else {
                currentColumn.append(c);
            }
        }
        columns.add(currentColumn.toString());

        return columns.toArray(new String[0]);
    }

    private Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return 0L;
        }
        try {
            String cleaned = value.replaceAll("[^0-9.Ee-]", "");
            if (cleaned.contains("E") || cleaned.contains("e")) {
                double doubleValue = Double.parseDouble(cleaned);
                return (long) doubleValue;
            }
            return Long.parseLong(cleaned);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private BufferedReader createBufferedReader(String csvFilePath) throws IOException {
        byte[] bytes;
        if (csvFilePath.startsWith("classpath:") || !Paths.get(csvFilePath).isAbsolute()) {
            String resourcePath = csvFilePath.startsWith("classpath:")
                    ? csvFilePath.substring("classpath:".length())
                    : csvFilePath;
            bytes = new ClassPathResource(resourcePath).getContentAsByteArray();
        } else {
            bytes = Files.readAllBytes(Paths.get(csvFilePath));
        }
        return new BufferedReader(new StringReader(KoreanText.decode(bytes)));
    }
}

