package com.onip.facm01.personnel;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Import des dossiers du personnel depuis un fichier Excel (.xlsx) : une ligne par personne, les
 * colonnes reconnues par leur titre (première ligne), dans n'importe quel ordre. Le matricule
 * identifie la personne (à défaut, son nom, cf. memePersonne) : s'il existe déjà, le dossier est mis à
 * jour avec les cellules remplies (une cellule vide n'efface rien) ; sinon un dossier est créé (matricule attribué automatiquement
 * aux recrutés qui n'en ont pas). Tout ou rien : à la moindre ligne en erreur, rien n'est importé
 * et la liste des lignes à corriger est renvoyée. Contrairement à la liste du personnel autorisé
 * (StaffImportService), un import n'efface jamais les dossiers absents du fichier.
 */
@Service
public class PersonnelImportService {

    public static final int LIGNES_MAX = 5000;

    /** Colonnes du fichier, avec leur titre dans le modèle et les autres titres acceptés. */
    enum Colonne {
        MATRICULE("Matricule", "Matricule ONIP ; vide pour un recruté : attribué automatiquement (REC-année-numéro)", "ONIP-00123"),
        NOM("Nom", "Obligatoire", "MUKENDI"),
        POSTNOM("Postnom", "", "KABONGO"),
        PRENOM("Prénom", "", "Jean"),
        SEXE("Sexe", "M ou F", "M"),
        DATE_NAISSANCE("Date de naissance", "jj/mm/aaaa", "14/03/1992"),
        LIEU_NAISSANCE("Lieu de naissance", "", "Kinshasa"),
        ETAT_CIVIL("État civil", "Célibataire, Marié(e), Divorcé(e), Veuf / veuve", "Marié(e)"),
        ENFANTS("Nombre d'enfants", "Nombre", "2"),
        NATIONALITE("Nationalité", "", "Congolaise"),
        PIECE_TYPE("Type de pièce", "Carte d'électeur, passeport...", "Carte d'électeur"),
        PIECE_NUMERO("N° de pièce", "", "1234567890"),
        TELEPHONE("Téléphone", "9 chiffres au moins", "+243 812 345 678"),
        EMAIL("E-mail", "", "jean.mukendi@exemple.cd"),
        ADRESSE("Adresse", "Avenue, numéro, quartier, commune", "Av. Kasa-Vubu 12, Q. Matonge, Kalamu"),
        NIVEAU("Niveau d'études", "", "Graduat"),
        TYPE("Type", "ONIP ou Recrue (Recrue si vide, pour un nouveau dossier)", "Recrue"),
        FONCTION("Fonction", "", "Agent recenseur"),
        GRADE("Grade", "Pour les agents de l'ONIP", ""),
        DATE_ENTREE("Date d'entrée", "jj/mm/aaaa", "01/12/2026"),
        STATUT("Statut", "Actif, Suspendu ou Sorti (Actif si vide)", "Actif"),
        DATE_SORTIE("Date de sortie", "Obligatoire si Sorti", ""),
        MOTIF_SORTIE("Motif de sortie", "", ""),
        URGENCE_NOM("Contact d'urgence", "Nom de la personne à prévenir", "Marie MUKENDI"),
        URGENCE_TEL("Téléphone d'urgence", "", "+243 998 765 432"),
        OBSERVATIONS("Observations", "", "");

        final String titre;
        final String aide;
        final String exemple;

        Colonne(String titre, String aide, String exemple) {
            this.titre = titre;
            this.aide = aide;
            this.exemple = exemple;
        }
    }

    private static final Map<String, Colonne> TITRES = new HashMap<>();

    static {
        for (Colonne c : Colonne.values()) {
            TITRES.put(cle(c.titre), c);
        }
        alias(Colonne.MATRICULE, "mat", "numero matricule", "n matricule", "matricule onip");
        alias(Colonne.PRENOM, "prenoms");
        alias(Colonne.DATE_NAISSANCE, "date naissance", "ne le", "nee le", "naissance");
        alias(Colonne.LIEU_NAISSANCE, "lieu naissance");
        alias(Colonne.ENFANTS, "enfants", "nombre enfants", "nbre enfants", "nb enfants");
        alias(Colonne.PIECE_TYPE, "piece", "piece d identite", "type piece");
        alias(Colonne.PIECE_NUMERO, "numero de piece", "numero piece", "n piece", "no piece", "numero piece d identite");
        alias(Colonne.TELEPHONE, "tel", "telephone 1", "contact", "numero de telephone");
        alias(Colonne.EMAIL, "email", "mail", "adresse e mail", "adresse email", "courriel");
        alias(Colonne.NIVEAU, "niveau etudes", "niveau d etude", "etudes", "diplome");
        alias(Colonne.TYPE, "type d agent", "categorie", "type de personnel");
        alias(Colonne.FONCTION, "poste");
        alias(Colonne.DATE_ENTREE, "date entree", "date d engagement", "date engagement", "date de recrutement");
        alias(Colonne.URGENCE_NOM, "personne a contacter", "contact urgence");
        alias(Colonne.URGENCE_TEL, "telephone urgence", "tel urgence");
    }

    private static void alias(Colonne c, String... titres) {
        for (String t : titres) {
            TITRES.put(cle(t), c);
        }
    }

    public record Rapport(int crees, int misAJour, int lies) {
    }

    /** Fichier refusé : les lignes à corriger, pour les afficher à l'utilisateur. */
    public static class ImportRefuse extends IllegalArgumentException {
        private final List<String> erreurs;

        public ImportRefuse(String message, List<String> erreurs) {
            super(message);
            this.erreurs = erreurs;
        }

        public List<String> getErreurs() {
            return erreurs;
        }
    }

    private final PersonnelService service;
    private final DossierRepository repository;

    public PersonnelImportService(PersonnelService service, DossierRepository repository) {
        this.service = service;
        this.repository = repository;
    }

    @Transactional
    public Rapport importer(MultipartFile fichier, String par) {
        if (fichier == null || fichier.isEmpty()) {
            throw new IllegalArgumentException("Choisissez un fichier Excel (.xlsx) à importer.");
        }
        List<Map<Colonne, String>> lignes = new ArrayList<>();
        List<Integer> numeros = new ArrayList<>();
        try (Workbook wb = WorkbookFactory.create(fichier.getInputStream())) {
            Sheet sheet = wb.getSheetAt(0);
            Row entete = sheet.getRow(sheet.getFirstRowNum());
            if (entete == null) {
                throw new IllegalArgumentException("Le fichier est vide.");
            }
            Map<Integer, Colonne> colonnes = new HashMap<>();
            for (Cell cell : entete) {
                Colonne c = TITRES.get(cle(texte(cell)));
                if (c != null && !colonnes.containsValue(c)) {
                    colonnes.put(cell.getColumnIndex(), c);
                }
            }
            if (!colonnes.containsValue(Colonne.NOM)) {
                throw new IllegalArgumentException("Colonne « Nom » introuvable sur la première ligne. Partez du modèle à télécharger sur cette page.");
            }
            for (int i = entete.getRowNum() + 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) {
                    continue;
                }
                Map<Colonne, String> valeurs = new EnumMap<>(Colonne.class);
                for (var e : colonnes.entrySet()) {
                    Cell cell = row.getCell(e.getKey());
                    String v = estDate(e.getValue()) ? dateTexte(cell) : texte(cell);
                    if (!v.isBlank()) {
                        valeurs.put(e.getValue(), v.trim());
                    }
                }
                if (valeurs.isEmpty()) {
                    continue;
                }
                lignes.add(valeurs);
                numeros.add(i + 1);
                if (lignes.size() > LIGNES_MAX) {
                    throw new IllegalArgumentException("Fichier trop long : " + LIGNES_MAX + " lignes au plus par import.");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Impossible de lire le fichier Excel", e);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Fichier Excel invalide ou illisible (format .xlsx attendu).");
        }
        if (lignes.isEmpty()) {
            throw new IllegalArgumentException("Aucune ligne à importer sous la ligne des titres.");
        }

        // 1. Contrôle de toutes les lignes, sans rien enregistrer.
        List<String> erreurs = new ArrayList<>();
        List<Dossier> existants = new ArrayList<>();
        List<PersonnelService.Formulaire> formulaires = new ArrayList<>();
        Set<String> vus = new HashSet<>();
        for (int i = 0; i < lignes.size(); i++) {
            Map<Colonne, String> v = lignes.get(i);
            try {
                String matricule = PersonnelService.matricule(v.get(Colonne.MATRICULE));
                if (matricule != null && !vus.add(matricule)) {
                    throw new IllegalArgumentException("matricule " + matricule + " présent plusieurs fois dans le fichier");
                }
                Dossier existant = matricule != null ? repository.findByMatriculeIgnoreCase(matricule).orElse(null)
                        : memePersonne(v);
                if (existant != null && matricule == null && !vus.add(existant.getMatricule())) {
                    throw new IllegalArgumentException(existant.getNomComplet() + " présent(e) plusieurs fois dans le fichier");
                }
                PersonnelService.Formulaire base = existant == null ? PersonnelService.Formulaire.vide() : PersonnelService.Formulaire.de(existant);
                PersonnelService.Formulaire f = service.normaliser(fusion(base, v), existant);
                existants.add(existant);
                // Matricule automatique (recruté sans matricule) : attribué à l'enregistrement, un par un.
                formulaires.add(existant == null && matricule == null ? avecMatricule(f, null) : f);
            } catch (IllegalArgumentException e) {
                erreurs.add("ligne " + numeros.get(i) + " : " + e.getMessage());
            }
        }
        if (!erreurs.isEmpty()) {
            throw new ImportRefuse("Rien n'a été importé : " + erreurs.size() + " ligne(s) à corriger.",
                    erreurs.subList(0, Math.min(50, erreurs.size())));
        }

        // 2. Enregistrement.
        int crees = 0;
        int maj = 0;
        // Les matricules donnés d'abord, puis les automatiques : un numéro automatique ne peut
        // pas prendre celui d'une ligne plus bas dans le fichier.
        List<Integer> ordre = new ArrayList<>();
        for (int i = 0; i < formulaires.size(); i++) {
            if (formulaires.get(i).matricule() != null) {
                ordre.add(i);
            }
        }
        for (int i = 0; i < formulaires.size(); i++) {
            if (formulaires.get(i).matricule() == null) {
                ordre.add(i);
            }
        }
        for (int i : ordre) {
            Dossier existant = existants.get(i);
            PersonnelService.Formulaire f = formulaires.get(i);
            if (f.matricule() == null) {
                f = avecMatricule(f, service.prochainMatriculeRecrue());
            }
            if (existant == null) {
                Dossier d = new Dossier(java.util.UUID.randomUUID(), f.matricule(), f.nom(), par);
                service.appliquer(d, f);
                repository.saveAndFlush(d);
                service.noter(d.getId(), par, "Création par import Excel (" + fichierNom(fichier) + ")");
                crees++;
            } else if (!PersonnelService.Formulaire.de(existant).equals(f)) {
                service.appliquer(existant, f);
                existant.touch(par);
                service.noter(existant.getId(), par, "Mise à jour par import Excel (" + fichierNom(fichier) + ")");
                maj++;
            }
        }
        int lies = service.lierAutomatiquement(par);
        return new Rapport(crees, maj, lies);
    }

    /**
     * Ligne sans matricule : la personne déjà enregistrée sous le même nom (mêmes mots, quel que
     * soit l'ordre, les accents et les majuscules). Parmi des homonymes, celle qui a la même date
     * de naissance ou le même téléphone ; si on ne peut pas trancher, la ligne est refusée.
     */
    private Dossier memePersonne(Map<Colonne, String> v) {
        String nom = String.join(" ", v.getOrDefault(Colonne.NOM, ""), v.getOrDefault(Colonne.POSTNOM, ""),
                v.getOrDefault(Colonne.PRENOM, ""));
        List<String> mots = PersonnelService.motsDuNom(nom);
        if (mots.isEmpty()) {
            return null;
        }
        List<Dossier> memeNom = repository.findAll().stream()
                .filter(d -> PersonnelService.motsDuNom(d.getNomComplet()).equals(mots)).toList();
        if (memeNom.size() <= 1) {
            return memeNom.isEmpty() ? null : memeNom.get(0);
        }
        LocalDate naissance = v.containsKey(Colonne.DATE_NAISSANCE) ? date(v.get(Colonne.DATE_NAISSANCE), "date de naissance") : null;
        String tel = PersonnelService.chiffres(v.get(Colonne.TELEPHONE));
        List<Dossier> precis = memeNom.stream()
                .filter(d -> (naissance != null && naissance.equals(d.getDateNaissance()))
                        || (!tel.isEmpty() && tel.equals(PersonnelService.chiffres(d.getTelephone()))))
                .toList();
        if (precis.size() == 1) {
            return precis.get(0);
        }
        throw new IllegalArgumentException(memeNom.size() + " dossiers portent déjà ce nom : indiquez le matricule");
    }

    private static String fichierNom(MultipartFile f) {
        String n = f.getOriginalFilename() == null ? "fichier" : f.getOriginalFilename();
        n = n.substring(n.replace('\\', '/').lastIndexOf('/') + 1);
        return n.length() > 80 ? n.substring(0, 80) : n;
    }

    private static PersonnelService.Formulaire avecMatricule(PersonnelService.Formulaire f, String matricule) {
        return new PersonnelService.Formulaire(matricule, f.nom(), f.postnom(), f.prenom(), f.sexe(), f.dateNaissance(),
                f.lieuNaissance(), f.etatCivil(), f.nombreEnfants(), f.nationalite(), f.pieceType(), f.pieceNumero(),
                f.telephone(), f.email(), f.adresse(), f.niveauEtudes(), f.type(), f.fonction(), f.grade(), f.dateEntree(),
                f.statut(), f.dateSortie(), f.motifSortie(), f.urgenceNom(), f.urgenceTelephone(), f.observations());
    }

    // Les cellules remplies remplacent les valeurs du dossier ; les vides les laissent telles quelles.
    private static PersonnelService.Formulaire fusion(PersonnelService.Formulaire b, Map<Colonne, String> v) {
        return new PersonnelService.Formulaire(
                v.getOrDefault(Colonne.MATRICULE, b.matricule()),
                v.getOrDefault(Colonne.NOM, b.nom()),
                v.getOrDefault(Colonne.POSTNOM, b.postnom()),
                v.getOrDefault(Colonne.PRENOM, b.prenom()),
                v.getOrDefault(Colonne.SEXE, b.sexe()),
                v.containsKey(Colonne.DATE_NAISSANCE) ? date(v.get(Colonne.DATE_NAISSANCE), "date de naissance") : b.dateNaissance(),
                v.getOrDefault(Colonne.LIEU_NAISSANCE, b.lieuNaissance()),
                v.getOrDefault(Colonne.ETAT_CIVIL, b.etatCivil()),
                v.containsKey(Colonne.ENFANTS) ? entier(v.get(Colonne.ENFANTS)) : b.nombreEnfants(),
                v.getOrDefault(Colonne.NATIONALITE, b.nationalite()),
                v.getOrDefault(Colonne.PIECE_TYPE, b.pieceType()),
                v.getOrDefault(Colonne.PIECE_NUMERO, b.pieceNumero()),
                v.getOrDefault(Colonne.TELEPHONE, b.telephone()),
                v.getOrDefault(Colonne.EMAIL, b.email()),
                v.getOrDefault(Colonne.ADRESSE, b.adresse()),
                v.getOrDefault(Colonne.NIVEAU, b.niveauEtudes()),
                v.containsKey(Colonne.TYPE) ? type(v.get(Colonne.TYPE)) : b.type(),
                v.getOrDefault(Colonne.FONCTION, b.fonction()),
                v.getOrDefault(Colonne.GRADE, b.grade()),
                v.containsKey(Colonne.DATE_ENTREE) ? date(v.get(Colonne.DATE_ENTREE), "date d'entrée") : b.dateEntree(),
                v.containsKey(Colonne.STATUT) ? statut(v.get(Colonne.STATUT)) : b.statut(),
                v.containsKey(Colonne.DATE_SORTIE) ? date(v.get(Colonne.DATE_SORTIE), "date de sortie") : b.dateSortie(),
                v.getOrDefault(Colonne.MOTIF_SORTIE, b.motifSortie()),
                v.getOrDefault(Colonne.URGENCE_NOM, b.urgenceNom()),
                v.getOrDefault(Colonne.URGENCE_TEL, b.urgenceTelephone()),
                v.getOrDefault(Colonne.OBSERVATIONS, b.observations()));
    }

    static TypePersonnel type(String raw) {
        String k = cle(raw);
        if (k.contains("onip")) {
            return TypePersonnel.AGENT_ONIP;
        }
        if (k.startsWith("recru") || k.contains("campagne") || k.startsWith("contractuel") || k.startsWith("temporaire")) {
            return TypePersonnel.RECRUE_CAMPAGNE;
        }
        throw new IllegalArgumentException("type « " + raw + " » non reconnu (ONIP ou Recrue)");
    }

    static StatutPersonnel statut(String raw) {
        String k = cle(raw);
        if (k.startsWith("actif") || k.startsWith("active") || k.startsWith("en service")) {
            return StatutPersonnel.ACTIF;
        }
        if (k.startsWith("suspend")) {
            return StatutPersonnel.SUSPENDU;
        }
        if (k.startsWith("sorti") || k.startsWith("parti") || k.startsWith("demission") || k.startsWith("licenci") || k.startsWith("fin")) {
            return StatutPersonnel.SORTI;
        }
        throw new IllegalArgumentException("statut « " + raw + " » non reconnu (Actif, Suspendu ou Sorti)");
    }

    private static Integer entier(String raw) {
        try {
            return (int) Math.round(Double.parseDouble(raw.replace(',', '.')));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("nombre d'enfants « " + raw + " » invalide");
        }
    }

    private static final List<DateTimeFormatter> FORMATS = List.of(
            DateTimeFormatter.ofPattern("d/M/uuuu"), DateTimeFormatter.ofPattern("d-M-uuuu"),
            DateTimeFormatter.ofPattern("d.M.uuuu"), DateTimeFormatter.ISO_LOCAL_DATE);

    static LocalDate date(String raw, String champ) {
        for (DateTimeFormatter f : FORMATS) {
            try {
                return LocalDate.parse(raw.trim(), f);
            } catch (DateTimeParseException ignored) {
                // format suivant
            }
        }
        throw new IllegalArgumentException(champ + " « " + raw + " » invalide (jj/mm/aaaa)");
    }

    private static boolean estDate(Colonne c) {
        return c == Colonne.DATE_NAISSANCE || c == Colonne.DATE_ENTREE || c == Colonne.DATE_SORTIE;
    }

    // Une date saisie comme date dans Excel arrive sous forme de nombre : on la remet en jj/mm/aaaa.
    private static String dateTexte(Cell cell) {
        if (cell != null && cell.getCellType() == CellType.NUMERIC && DateUtil.isValidExcelDate(cell.getNumericCellValue())) {
            return DateUtil.getLocalDateTime(cell.getNumericCellValue()).toLocalDate()
                    .format(DateTimeFormatter.ofPattern("dd/MM/uuuu"));
        }
        return texte(cell);
    }

    private static final DataFormatter FORMATTER = new DataFormatter(java.util.Locale.FRANCE);

    private static String texte(Cell cell) {
        if (cell == null) {
            return "";
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            double d = cell.getNumericCellValue();
            // Numéros (téléphone, pièce) saisis comme nombres : pas de « 8,12E+08 ».
            if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                return String.valueOf((long) d);
            }
        }
        return FORMATTER.formatCellValue(cell).trim();
    }

    static String cle(String s) {
        return PersonnelService.cle(s).replaceAll("[^a-z0-9]+", " ").trim();
    }

    // ---------------------------------------------------------------- modèle à remplir

    public byte[] modele() {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Font gras = wb.createFont();
            gras.setFontName("Arial");
            gras.setBold(true);
            gras.setColor(IndexedColors.WHITE.getIndex());
            CellStyle titre = wb.createCellStyle();
            titre.setFont(gras);
            titre.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            titre.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Font normal = wb.createFont();
            normal.setFontName("Arial");
            CellStyle texte = wb.createCellStyle();
            texte.setFont(normal);
            texte.setDataFormat(wb.createDataFormat().getFormat("@"));
            Font grasNoir = wb.createFont();
            grasNoir.setFontName("Arial");
            grasNoir.setBold(true);
            CellStyle titreAide = wb.createCellStyle();
            titreAide.setFont(grasNoir);

            Sheet s = wb.createSheet("Personnel");
            Row r = s.createRow(0);
            Colonne[] cols = Colonne.values();
            for (int i = 0; i < cols.length; i++) {
                Cell c = r.createCell(i);
                c.setCellValue(cols[i].titre);
                c.setCellStyle(titre);
                s.setColumnWidth(i, Math.max(14, cols[i].titre.length() + 4) * 256);
                // Colonnes en texte : les dates et numéros restent tels que saisis.
                s.setDefaultColumnStyle(i, texte);
            }
            s.createFreezePane(0, 1);

            Sheet aide = wb.createSheet("Aide");
            String[] lignesAide = {
                    "Une ligne par personne, sous la ligne des titres de l'onglet « Personnel ». Seul le nom est obligatoire.",
                    "Le matricule identifie la personne : s'il existe déjà, son dossier est mis à jour avec les cellules remplies (une cellule vide n'efface rien).",
                    "Sans matricule, la personne est reconnue par son nom (et, entre homonymes, par sa date de naissance ou son téléphone) : réimporter le même fichier ne crée pas de doublons.",
                    "Si une seule ligne contient une erreur, rien n'est importé : la page indique les lignes à corriger.",
                    "Après l'import, chaque dossier est lié au compte de l'application qui lui correspond (même matricule, même e-mail ou même nom)."
            };
            int n = 0;
            for (String l : lignesAide) {
                aide.createRow(n++).createCell(0).setCellValue(l);
            }
            n++;
            Row t = aide.createRow(n++);
            String[] entetes = {"Colonne", "À savoir", "Exemple"};
            for (int i = 0; i < 3; i++) {
                t.createCell(i).setCellValue(entetes[i]);
                t.getCell(i).setCellStyle(titreAide);
            }
            for (Colonne c : cols) {
                Row l = aide.createRow(n++);
                l.createCell(0).setCellValue(c.titre);
                l.createCell(1).setCellValue(c.aide);
                l.createCell(2).setCellValue(c.exemple);
            }
            aide.setColumnWidth(0, 26 * 256);
            aide.setColumnWidth(1, 70 * 256);
            aide.setColumnWidth(2, 36 * 256);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
