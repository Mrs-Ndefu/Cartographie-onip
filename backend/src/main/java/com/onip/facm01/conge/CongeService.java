package com.onip.facm01.conge;

import com.onip.facm01.personnel.Dossier;
import com.onip.facm01.personnel.DossierRepository;
import com.onip.facm01.personnel.PersonnelService;
import com.onip.facm01.personnel.StatutPersonnel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Congés et permissions : saisie par les RH, approbation ou refus, annulation ; tracés dans le journal du dossier. */
@Service
public class CongeService {

    private static final DateTimeFormatter JJ_MM = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final CongeRepository repository;
    private final DossierRepository dossiers;
    private final PersonnelService personnel;

    public CongeService(CongeRepository repository, DossierRepository dossiers, PersonnelService personnel) {
        this.repository = repository;
        this.dossiers = dossiers;
        this.personnel = personnel;
    }

    public Conge get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Congé introuvable."));
    }

    public List<Conge> lister(StatutConge statut, boolean enCours) {
        LocalDate today = PersonnelService.today();
        return repository.findAll().stream()
                .filter(c -> statut == null || c.getStatut() == statut)
                .filter(c -> !enCours || (c.getStatut() == StatutConge.APPROUVE && c.couvre(today)))
                .sorted(Comparator.comparing(Conge::getDateDebut).reversed())
                .toList();
    }

    public List<Conge> deDossier(UUID dossierId) {
        return repository.findByDossier_IdOrderByDateDebutDesc(dossierId);
    }

    /** Personnes en congé approuvé aujourd'hui. */
    public long enCongeAujourdhui() {
        LocalDate today = PersonnelService.today();
        return repository.findByStatut(StatutConge.APPROUVE).stream().filter(c -> c.couvre(today)).count();
    }

    public long enAttente() {
        return repository.findByStatut(StatutConge.DEMANDE).size();
    }

    /** Congés approuvés et payés d'une personne qui touchent la période. */
    public List<Conge> payesApprouves(UUID dossierId, LocalDate du, LocalDate au) {
        return repository.findByDossier_IdOrderByDateDebutDesc(dossierId).stream()
                .filter(c -> c.getStatut() == StatutConge.APPROUVE && c.isPaye())
                .filter(c -> !c.getDateFin().isBefore(du) && !c.getDateDebut().isAfter(au))
                .toList();
    }

    @Transactional
    public Conge creer(UUID dossierId, TypeConge type, LocalDate debut, LocalDate fin, Boolean paye, String motif, String par) {
        Dossier d = dossierId == null ? null : dossiers.findById(dossierId).orElse(null);
        if (d == null) {
            throw new IllegalArgumentException("Choisissez la personne.");
        }
        if (d.getStatut() == StatutPersonnel.SORTI) {
            throw new IllegalArgumentException(d.getNomComplet() + " est sorti(e) du personnel.");
        }
        if (type == null) {
            throw new IllegalArgumentException("Choisissez le type de congé.");
        }
        if (debut == null || fin == null) {
            throw new IllegalArgumentException("Les dates de début et de fin sont obligatoires.");
        }
        if (fin.isBefore(debut)) {
            throw new IllegalArgumentException("La date de fin est avant la date de début.");
        }
        if (fin.isAfter(debut.plusDays(180))) {
            throw new IllegalArgumentException("Un congé dure six mois au plus.");
        }
        String m = motif == null || motif.isBlank() ? null : motif.trim();
        if (m != null && m.length() > 500) {
            throw new IllegalArgumentException("Le motif est trop long (500 caractères au plus).");
        }
        for (Conge autre : repository.findByDossier_IdOrderByDateDebutDesc(d.getId())) {
            boolean actif = autre.getStatut() == StatutConge.DEMANDE || autre.getStatut() == StatutConge.APPROUVE;
            if (actif && !debut.isAfter(autre.getDateFin()) && !fin.isBefore(autre.getDateDebut())) {
                throw new IllegalArgumentException("Chevauche un autre congé (" + autre.getType().label() + " du "
                        + autre.getDateDebut().format(JJ_MM) + " au " + autre.getDateFin().format(JJ_MM) + ").");
            }
        }
        Conge c = repository.save(new Conge(d, type, debut, fin, paye != null ? paye : type.payeParDefaut(), m, par));
        personnel.noter(d.getId(), par, type.label() + " demandé du " + debut.format(JJ_MM) + " au " + fin.format(JJ_MM));
        return c;
    }

    @Transactional
    public Conge decider(UUID id, boolean approuve, String motif, String par) {
        Conge c = get(id);
        if (c.getStatut() != StatutConge.DEMANDE) {
            throw new IllegalArgumentException("Ce congé a déjà été traité.");
        }
        if (!approuve && (motif == null || motif.isBlank())) {
            throw new IllegalArgumentException("Indiquez le motif du refus.");
        }
        c.decider(approuve ? StatutConge.APPROUVE : StatutConge.REFUSE, par, motif == null || motif.isBlank() ? null : motif.trim());
        personnel.noter(c.getDossier().getId(), par, c.getType().label() + " du " + c.getDateDebut().format(JJ_MM)
                + (approuve ? " approuvé" : " refusé : " + motif.trim()));
        return c;
    }

    @Transactional
    public Conge annuler(UUID id, String par) {
        Conge c = get(id);
        if (c.getStatut() == StatutConge.ANNULE || c.getStatut() == StatutConge.REFUSE) {
            throw new IllegalArgumentException("Ce congé est déjà " + c.getStatut().label().toLowerCase() + ".");
        }
        c.decider(StatutConge.ANNULE, par, null);
        personnel.noter(c.getDossier().getId(), par, c.getType().label() + " du " + c.getDateDebut().format(JJ_MM) + " annulé");
        return c;
    }
}
