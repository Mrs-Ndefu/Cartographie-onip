package com.onip.facm01.dashboard;

import com.onip.facm01.household.HouseholdMemberRepository;
import com.onip.facm01.household.HouseholdRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class DashboardService {

    public static final ZoneId ZONE = ZoneId.of("Africa/Kinshasa");

    /**
     * Jour (heure de Kinshasa) d'une date lue par une requête SQL brute : selon la base et le
     * pilote, la colonne arrive en Timestamp, OffsetDateTime, Instant ou LocalDateTime.
     */
    public static java.time.LocalDate jour(Object v) {
        if (v instanceof java.sql.Timestamp t) return t.toInstant().atZone(ZONE).toLocalDate();
        if (v instanceof java.time.OffsetDateTime o) return o.atZoneSameInstant(ZONE).toLocalDate();
        if (v instanceof java.time.Instant i) return i.atZone(ZONE).toLocalDate();
        if (v instanceof java.time.ZonedDateTime z) return z.withZoneSameInstant(ZONE).toLocalDate();
        if (v instanceof java.time.LocalDateTime l) return l.toLocalDate();
        if (v instanceof java.util.Date d) return d.toInstant().atZone(ZONE).toLocalDate();
        throw new IllegalArgumentException("Date inattendue : " + v);
    }
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MM/yyyy");

    private final HouseholdRepository householdRepository;
    private final HouseholdMemberRepository householdMemberRepository;

    public DashboardService(HouseholdRepository householdRepository, HouseholdMemberRepository householdMemberRepository) {
        this.householdRepository = householdRepository;
        this.householdMemberRepository = householdMemberRepository;
    }

    public RegistrationCounts registrationCounts() {
        List<Instant> createdAts = householdRepository.findAllCreatedAt();
        ZonedDateTime now = ZonedDateTime.now(ZONE);
        Instant startOfDay = now.toLocalDate().atStartOfDay(ZONE).toInstant();
        Instant startOfMonth = now.toLocalDate().withDayOfMonth(1).atStartOfDay(ZONE).toInstant();
        Instant startOfYear = now.toLocalDate().withDayOfYear(1).atStartOfDay(ZONE).toInstant();

        long today = createdAts.stream().filter(i -> !i.isBefore(startOfDay)).count();
        long thisMonth = createdAts.stream().filter(i -> !i.isBefore(startOfMonth)).count();
        long thisYear = createdAts.stream().filter(i -> !i.isBefore(startOfYear)).count();

        return new RegistrationCounts(today, thisMonth, thisYear);
    }

    // Volontairement tous ménages confondus (archivés ou non) : ce compteur ne doit pas bouger
    // quand un ménage est archivé/restauré, seul le compteur "Archivés" reflète ce mouvement.
    public long populationTotal() {
        return householdMemberRepository.count();
    }

    // Bornes [début de journée, fin de journée] dans le fuseau du projet, pour convertir un
    // filtre de date (saisi par l'admin comme un simple LocalDate) en Instant pour la requête.
    public static Instant startOfDay(LocalDate date) {
        return date.atStartOfDay(ZONE).toInstant();
    }

    public static Instant endOfDay(LocalDate date) {
        return date.plusDays(1).atStartOfDay(ZONE).toInstant().minusNanos(1);
    }

    public List<MonthlyCount> monthlyRegistrations(int monthsBack) {
        List<Instant> createdAts = householdRepository.findAllCreatedAt();
        YearMonth current = YearMonth.now(ZONE);

        List<YearMonth> months = new ArrayList<>();
        for (int i = monthsBack - 1; i >= 0; i--) {
            months.add(current.minusMonths(i));
        }

        Map<YearMonth, Long> counts = createdAts.stream()
                .collect(Collectors.groupingBy(instant -> YearMonth.from(instant.atZone(ZONE)), Collectors.counting()));

        return months.stream()
                .map(ym -> new MonthlyCount(ym.format(MONTH_LABEL), counts.getOrDefault(ym, 0L)))
                .toList();
    }

    public record RegistrationCounts(long today, long thisMonth, long thisYear) {
    }

    public record MonthlyCount(String label, long count) {
    }
}
