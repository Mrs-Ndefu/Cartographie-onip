package com.onip.facm01.paie;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** État de paie au format Excel : une ligne par élément de paie, puis les totaux par devise. */
final class PaieExport {

    private static final String[] ENTETES = {"Matricule", "Nom", "Type", "Élément", "Campagne", "Calcul", "Quantité", "Taux",
            "Montant de base", "Primes", "Brut", "Retenues", "Détail des retenues", "Net à payer", "Devise", "Paiement", "Motif d'ajustement", "Alerte"};
    private static final DateTimeFormatter HORODATAGE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.of("Africa/Kinshasa"));

    private PaieExport() {
    }

    static byte[] xlsx(EtatPaie etat, List<LignePaie> lignes) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("Paie " + etat.getMois().getYear() + "-" + String.format("%02d", etat.getMois().getMonthValue()));
            Font gras = wb.createFont();
            gras.setBold(true);
            gras.setFontName("Arial");
            Font normal = wb.createFont();
            normal.setFontName("Arial");
            CellStyle titre = wb.createCellStyle();
            titre.setFont(gras);
            CellStyle entete = wb.createCellStyle();
            entete.setFont(gras);
            entete.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            entete.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            entete.setBorderBottom(BorderStyle.THIN);
            entete.setWrapText(true);
            CellStyle texte = wb.createCellStyle();
            texte.setFont(normal);
            CellStyle nombre = wb.createCellStyle();
            nombre.setFont(normal);
            nombre.setDataFormat(wb.createDataFormat().getFormat("#,##0.00"));
            CellStyle total = wb.createCellStyle();
            total.setFont(gras);
            total.setDataFormat(wb.createDataFormat().getFormat("#,##0.00"));
            total.setBorderTop(BorderStyle.THIN);

            int r = 0;
            texte(sh.createRow(r++), 0, "ONIP — État de paie de " + etat.getLibelle(), titre);
            String statut = "Statut : " + etat.getStatut().label();
            if (etat.getValideAt() != null) {
                statut += " — validé le " + HORODATAGE.format(etat.getValideAt()) + " par " + etat.getValidePar();
            }
            if (etat.getPayeAt() != null) {
                statut += " — payé le " + HORODATAGE.format(etat.getPayeAt());
            }
            texte(sh.createRow(r++), 0, statut, texte);
            r++;
            Row h = sh.createRow(r++);
            for (int i = 0; i < ENTETES.length; i++) {
                texte(h, i, ENTETES[i], entete);
            }
            int premiere = r;
            for (LignePaie l : lignes) {
                Row row = sh.createRow(r++);
                int c = 0;
                texte(row, c++, l.getDossier().getMatricule(), texte);
                texte(row, c++, l.getDossier().getNomComplet(), texte);
                texte(row, c++, l.getDossier().getType().label(), texte);
                texte(row, c++, l.getLibelle(), texte);
                texte(row, c++, l.getCampagne() == null ? "" : l.getCampagne().getNom(), texte);
                texte(row, c++, l.getDetailCalcul(), texte);
                nombre(row, c++, l.getQuantite(), nombre);
                nombre(row, c++, l.getTaux(), nombre);
                nombre(row, c++, l.getMontantBase(), nombre);
                nombre(row, c++, l.getPrimes(), nombre);
                nombre(row, c++, l.getBrut(), nombre);
                nombre(row, c++, l.getRetenuesTotales(), nombre);
                texte(row, c++, l.getDetailRetenues(), texte);
                nombre(row, c++, l.getNet(), nombre);
                texte(row, c++, l.getDevise(), texte);
                texte(row, c++, l.getPaiement(), texte);
                texte(row, c++, l.getMotifAjustement(), texte);
                texte(row, c, l.getAlerte(), texte);
            }
            int derniere = r - 1;
            r++;
            // Totaux par devise : formules, pour que le fichier reste juste si on le retouche.
            for (PaieService.Total t : PaieService.totaux(lignes)) {
                Row row = sh.createRow(r++);
                texte(row, 9, "Total " + t.devise(), titre);
                String plage = "O" + (premiere + 1) + ":O" + (derniere + 1);
                for (int[] col : new int[][]{{10, 'K'}, {11, 'L'}, {13, 'N'}}) {
                    Cell cell = row.createCell(col[0]);
                    String colonne = String.valueOf((char) col[1]);
                    cell.setCellFormula("SUMIFS(" + colonne + (premiere + 1) + ":" + colonne + (derniere + 1) + "," + plage + ",\"" + t.devise() + "\")");
                    cell.setCellStyle(total);
                }
                texte(row, 14, t.devise(), titre);
            }
            int[] largeurs = {14, 28, 16, 30, 26, 40, 10, 12, 16, 12, 16, 14, 36, 16, 8, 30, 30, 40};
            for (int i = 0; i < largeurs.length; i++) {
                sh.setColumnWidth(i, largeurs[i] * 256);
            }
            sh.createFreezePane(2, premiere);
            wb.setForceFormulaRecalculation(true);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void texte(Row row, int col, String v, CellStyle style) {
        Cell c = row.createCell(col);
        if (v != null) {
            c.setCellValue(v);
        }
        c.setCellStyle(style);
    }

    private static void nombre(Row row, int col, BigDecimal v, CellStyle style) {
        Cell c = row.createCell(col);
        if (v != null) {
            c.setCellValue(v.doubleValue());
        }
        c.setCellStyle(style);
    }
}
