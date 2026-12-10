package com.onip.facm01.site;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.onip.facm01.site.dto.SiteSyncItem;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class DateSaisieTest {

    @Test
    void isoDateIsKept() {
        assertThat(DateSaisie.parse("2026-12-09")).isEqualTo(LocalDate.of(2026, 12, 9));
    }

    @Test
    void dayFirstTypingIsRecovered() {
        // 09122026 tapé dans un champ AAAA-MM-JJ par l'application 2.2.
        assertThat(DateSaisie.parse("0912-20-26")).isEqualTo(LocalDate.of(2026, 12, 9));
        assertThat(DateSaisie.parse("09/12/2026")).isEqualTo(LocalDate.of(2026, 12, 9));
    }

    @Test
    void impossibleOrIncompleteDatesAreIgnored() {
        assertThat(DateSaisie.parse("2026-13-45")).isNull();
        assertThat(DateSaisie.parse("2026-12")).isNull();
        assertThat(DateSaisie.parse("")).isNull();
        assertThat(DateSaisie.parse(null)).isNull();
    }

    @Test
    void syncItemNoLongerRejectsDayFirstDate() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        String json = """
                {"id":"6f1c2a1e-1111-4222-8333-944455556666","dateEvaluation":"0912-20-26",
                 "createdAt":"2026-12-09T10:00:00Z","updatedAt":"2026-12-09T10:00:00Z"}
                """;
        SiteSyncItem item = mapper.readValue(json, SiteSyncItem.class);
        assertThat(item.dateEvaluation()).isEqualTo(LocalDate.of(2026, 12, 9));
    }
}
