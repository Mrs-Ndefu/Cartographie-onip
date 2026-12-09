package com.onip.facm01.agent;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

// Fichier du personnel : nom, e-mail facultatif, rôle obligatoire.
class StaffImportServiceTest {

    private static MockMultipartFile xlsx(String[]... rows) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet();
            for (int i = 0; i < rows.length; i++) {
                var row = sheet.createRow(i);
                for (int c = 0; c < rows[i].length; c++) {
                    row.createCell(c).setCellValue(rows[i][c]);
                }
            }
            wb.write(out);
            return new MockMultipartFile("file", "personnel.xlsx", null, out.toByteArray());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void importsPeopleWithOrWithoutEmailWhenEveryRoleIsKnown() throws Exception {
        StaffMemberRepository repo = mock(StaffMemberRepository.class);
        int n = new StaffImportService(repo).importFrom(xlsx(
                new String[]{"Nom", "Email", "Rôle"},
                new String[]{"Ilunga Kabeya", "", "chef equipe"},
                new String[]{"Mbuyi Tshala", "Mbuyi@Onip.cd", "Agent"},
                new String[]{"Kasongo Banza", "", "Chef d'équipe"}));
        assertThat(n).isEqualTo(3);
        ArgumentCaptor<List<StaffMember>> saved = ArgumentCaptor.forClass(List.class);
        verify(repo).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(StaffMember::getRole)
                .containsExactly(AgentRole.CHEF_EQUIPE, AgentRole.AGENT, AgentRole.CHEF_EQUIPE);
        assertThat(saved.getValue().get(0).getEmail()).isNull();
        assertThat(saved.getValue().get(1).getEmail()).isEqualTo("mbuyi@onip.cd");
    }

    @Test
    void refusesTheWholeFileWhenARoleIsMissingOrUnknown() throws Exception {
        StaffMemberRepository repo = mock(StaffMemberRepository.class);
        assertThatThrownBy(() -> new StaffImportService(repo).importFrom(xlsx(
                new String[]{"Nom", "Email", "Rôle"},
                new String[]{"Ilunga Kabeya", "", "Agent"},
                new String[]{"Mbuyi Tshala", "", ""},
                new String[]{"Kasongo Banza", "", "Chauffeur"})))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rôle est obligatoire")
                .hasMessageContaining("ligne 3 (Mbuyi Tshala, rôle vide)")
                .hasMessageContaining("ligne 4 (Kasongo Banza, rôle « Chauffeur » inconnu)");
        verify(repo, never()).saveAll(any());
        verify(repo, never()).deleteAll();
    }
}
