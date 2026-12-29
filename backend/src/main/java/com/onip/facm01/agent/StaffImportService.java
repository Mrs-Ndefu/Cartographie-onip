package com.onip.facm01.agent;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Import du fichier Excel (.xlsx) listant le personnel autorisé (colonne A : nom, colonne B :
// e-mail — facultatif : beaucoup d'agents en province n'en ont pas, ils se connecteront avec leur
// matricule —, colonne C : rôle — obligatoire) — déposé par un ADMIN dans "Gérer les agents". Chaque
// import REMPLACE la liste précédente : le fichier est censé être la liste à jour, pas un ajout
// au fur et à mesure.
@Service
public class StaffImportService {

    private final StaffMemberRepository staffMemberRepository;

    public StaffImportService(StaffMemberRepository staffMemberRepository) {
        this.staffMemberRepository = staffMemberRepository;
    }

    @Transactional
    public int importFrom(MultipartFile file) {
        return importFrom(file, java.util.EnumSet.allOf(AgentRole.class));
    }

    /** rolesPermis : rôles que l'auteur de l'import peut faire figurer dans la liste (cf. AgentRole.rolesCreablesDepuisLaListe). */
    @Transactional
    public int importFrom(MultipartFile file, Set<AgentRole> rolesPermis) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Choisissez un fichier Excel (.xlsx) à importer");
        }
        List<StaffMember> parsed = parse(file, rolesPermis);
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException(
                    "Aucune ligne valide trouvée (colonnes attendues : nom, e-mail facultatif, rôle obligatoire — première ligne ignorée si c'est un en-tête)");
        }
        // Remplace l'intégralité de la liste précédente par celle du fichier importé. Le flush
        // après deleteAll() est nécessaire : sans lui, Hibernate peut exécuter les INSERT avant
        // les DELETE dans la même transaction (il regroupe par type d'opération, pas par ordre
        // d'appel), ce qui viole la contrainte unique sur l'email si une même adresse réapparaît
        // d'un import à l'autre.
        staffMemberRepository.deleteAll();
        staffMemberRepository.flush();
        staffMemberRepository.saveAll(parsed);
        return parsed.size();
    }

    private List<StaffMember> parse(MultipartFile file, Set<AgentRole> rolesPermis) {
        List<StaffMember> result = new ArrayList<>();
        List<String> missingRole = new ArrayList<>();
        List<String> roleReserve = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Instant now = Instant.now();
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getSheetAt(0);
            for (Row row : sheet) {
                // La première ligne est un en-tête ("Nom", "Email"...) si sa 2e colonne n'est pas
                // une adresse mail valide — on l'ignore dans ce cas, sinon on la traite comme une
                // ligne de données (fichier sans en-tête).
                String fullName = cellText(row, 0);
                String email = Identifiers.normalize(cellText(row, 1));
                String roleText = cellText(row, 2);
                // Ligne vide, ou en-tête (« Nom », « Nom complet »...) d'un fichier sans e-mails.
                if (fullName.isBlank() || (row.getRowNum() == 0 && fullName.toLowerCase().startsWith("nom"))) {
                    continue;
                }
                // En-tête (« Email »), e-mail mal formé, ou personne déjà vue (même e-mail, ou même
                // nom pour une personne sans e-mail) : ligne ignorée.
                if (!email.isEmpty() && !Identifiers.isEmail(email)) {
                    continue;
                }
                if (!seen.add(email.isEmpty() ? "nom:" + fullName.trim().toLowerCase() : email)) {
                    continue;
                }
                // Rôle obligatoire : une ligne sans rôle reconnu fait refuser tout l'import (avec la
                // liste des lignes à corriger) plutôt que d'oublier quelqu'un sans le dire.
                AgentRole role = parseRole(roleText);
                if (role == null) {
                    missingRole.add("ligne " + (row.getRowNum() + 1) + " (" + fullName.trim()
                            + (roleText.isBlank() ? ", rôle vide" : ", rôle « " + roleText + " » inconnu") + ")");
                    continue;
                }
                if (!rolesPermis.contains(role)) {
                    roleReserve.add("ligne " + (row.getRowNum() + 1) + " (" + fullName.trim() + ", " + role.label() + ")");
                    continue;
                }
                result.add(new StaffMember(UUID.randomUUID(), email.isEmpty() ? null : email, fullName.trim(), role, now));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Impossible de lire le fichier Excel", e);
        } catch (Exception e) {
            throw new IllegalArgumentException("Fichier Excel invalide ou illisible : " + e.getMessage());
        }
        if (!roleReserve.isEmpty()) {
            throw new IllegalArgumentException("Rôle réservé à l'administrateur (seuls "
                    + rolesPermis.stream().map(AgentRole::label).collect(Collectors.joining(", "))
                    + " sont permis) : " + String.join(" ; ", roleReserve.subList(0, Math.min(10, roleReserve.size())))
                    + (roleReserve.size() > 10 ? " … (" + roleReserve.size() + " lignes en tout)" : "") + ".");
        }
        if (!missingRole.isEmpty()) {
            throw new IllegalArgumentException("Le rôle est obligatoire (colonne C : "
                    + Arrays.stream(AgentRole.values()).filter(x -> x != AgentRole.GESTIONNAIRE_RH)
                    .map(AgentRole::label).collect(Collectors.joining(", "))
                    + "). À corriger : " + String.join(" ; ", missingRole.subList(0, Math.min(10, missingRole.size())))
                    + (missingRole.size() > 10 ? " … (" + missingRole.size() + " lignes en tout)" : "") + ".");
        }
        return result;
    }

    private static String cellText(Row row, int index) {
        Cell cell = row.getCell(index);
        if (cell == null) {
            return "";
        }
        String text = switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> new BigDecimal(cell.getNumericCellValue()).toPlainString();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            default -> cell.toString();
        };
        return text.trim();
    }

    // Accepte le nom exact du rôle (ex. "SUPERVISEUR", insensible à la casse) ou son libellé
    // affiché dans l'application (ex. "Superviseur", cf. AgentRole.label()).
    private static AgentRole parseRole(String text) {
        AgentRole r = parseRoleBrut(text);
        // L'ancien rôle « Gestionnaire RH » est devenu « DGA Finances et RH ».
        return r == AgentRole.GESTIONNAIRE_RH ? AgentRole.DGA_FINANCES : r;
    }

    private static AgentRole parseRoleBrut(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        String key = roleKey(trimmed);
        try {
            return AgentRole.valueOf(trimmed.toUpperCase().replace(' ', '_'));
        } catch (IllegalArgumentException ignored) {
            // Pas le nom exact de l'enum : on essaie le libellé affiché (ex. "Super admin").
        }
        // Libellé affiché ou nom, sans tenir compte des accents, majuscules, apostrophes, tirets
        // et espaces : « Chef d'équipe », « chef equipe », « CHEF_EQUIPE »...
        for (AgentRole candidate : AgentRole.values()) {
            if (roleKey(candidate.label()).equals(key) || roleKey(candidate.name()).equals(key)) {
                return candidate;
            }
        }
        return null;
    }

    private static String roleKey(String text) {
        String noAccents = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String lower = noAccents.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        // « Chef d'équipe » → « chefdequipe », « chef equipe » → « chefequipe » : même rôle.
        return lower.replace("chefde", "chef");
    }
}
