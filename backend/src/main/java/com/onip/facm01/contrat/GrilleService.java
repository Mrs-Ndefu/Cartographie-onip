package com.onip.facm01.contrat;

import com.onip.facm01.agent.AgentRole;
import com.onip.facm01.campagne.Campagne;
import com.onip.facm01.campagne.CampagneRepository;
import com.onip.facm01.campagne.CampagneStatut;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Grille de rémunération par campagne : le montant de chaque catégorie (fonction) est fixé une
 * fois ici, et chaque contrat de la campagne le reprend. Un montant différent dans un contrat est
 * une dérogation, avec un motif obligatoire (cf. ContratService.appliquer).
 */
@Service
public class GrilleService {

    /** Ligne de la grille et nombre de membres de l'équipe classés dans cette catégorie. */
    public record Ligne(Bareme bareme, long membres) {
    }

    /** Profils proposés pour les catégories de la grille et la fonction des contrats (« Autre » reste possible). */
    public static final List<String> PROFILS = List.of("Agent recenseur", "Chef d'équipe", "Superviseur", "Super-superviseur",
            "Chauffeur", "Logisticien");

    private final BaremeRepository repository;
    private final CampagneRepository campagnes;
    private final ContratRepository contrats;
    private final com.onip.facm01.campagne.CampagneMembreRepository membres;

    public GrilleService(BaremeRepository repository, CampagneRepository campagnes, ContratRepository contrats,
                         com.onip.facm01.campagne.CampagneMembreRepository membres) {
        this.repository = repository;
        this.campagnes = campagnes;
        this.contrats = contrats;
        this.membres = membres;
    }

    /** Remplir la grille : RH et administrateurs (ceux qui préparent la paie). */
    public static boolean peutGerer(AgentRole role) {
        return role.canSetMontants();
    }

    public static String cle(String fonction) {
        return fonction == null ? "" : fonction.trim().replaceAll("\\s+", " ").toLowerCase(Locale.FRENCH);
    }

    public List<Bareme> grille(UUID campagneId) {
        return repository.findByCampagne_IdOrderByFonctionAsc(campagneId);
    }

    public Optional<Bareme> trouver(UUID campagneId, String fonction) {
        String k = cle(fonction);
        return grille(campagneId).stream().filter(b -> cle(b.getFonction()).equals(k)).findFirst();
    }

    public List<Ligne> lignes(UUID campagneId) {
        List<com.onip.facm01.campagne.CampagneMembre> equipe = membres.findByCampagne_Id(campagneId);
        return grille(campagneId).stream()
                .map(b -> new Ligne(b, equipe.stream().filter(m -> cle(m.getCategorie()).equals(cle(b.getFonction()))).count()))
                .toList();
    }

    /** Pour le formulaire de contrat : grille de chaque campagne, en données simples (JSON). */
    public Map<String, List<Map<String, String>>> pourFormulaire(List<Campagne> liste) {
        Map<String, List<Map<String, String>>> out = new LinkedHashMap<>();
        liste.forEach(c -> out.put(c.getId().toString(), new java.util.ArrayList<>()));
        repository.findByCampagne_IdIn(liste.stream().map(Campagne::getId).toList()).stream()
                .sorted(java.util.Comparator.comparing(Bareme::getFonction, String.CASE_INSENSITIVE_ORDER))
                .forEach(b -> out.computeIfAbsent(b.getCampagne().getId().toString(), k -> new java.util.ArrayList<>())
                        .add(Map.of("fonction", b.getFonction(), "mode", b.getMode().name(),
                                "montant", b.getMontant().stripTrailingZeros().toPlainString(),
                                "devise", b.getDevise(), "lisible", b.getLisible()
                                + (b.getDecomposition() == null ? "" : " (" + b.getDecomposition() + ")"))));
        return out;
    }

    @Transactional
    public Bareme enregistrer(UUID campagneId, UUID baremeId, String fonction, ModeRemuneration mode, BigDecimal montant,
                              String devise, String par) {
        return enregistrer(campagneId, baremeId, fonction, mode, montant, null, null, devise, par);
    }

    /**
     * Mode journalier : transport et prime journaliers, le montant par jour étant leur somme (l'extra,
     * propre à chaque agent, s'ajoute sur son contrat). Mode mensuel : de même, transport et prime du
     * mois, le montant mensuel étant leur somme. Autres modes : le montant seul.
     */
    public Bareme enregistrer(UUID campagneId, UUID baremeId, String fonction, ModeRemuneration mode, BigDecimal montant,
                              BigDecimal transport, BigDecimal prime, String devise, String par) {
        return enregistrer(campagneId, baremeId, fonction, mode, montant, transport, prime, null, devise, par);
    }

    public Bareme enregistrer(UUID campagneId, UUID baremeId, String fonction, ModeRemuneration mode, BigDecimal montant,
                              BigDecimal transport, BigDecimal prime, BigDecimal extra, String devise, String par) {
        return enregistrer(campagneId, baremeId, fonction, mode, montant, transport, prime, extra, null, devise, par);
    }

    /**
     * Avec l'extra de la catégorie (journalier ou mensuel), compris dans le montant, et la prime
     * spéciale par jour de présence coché, en plus du montant.
     */
    @Transactional
    public Bareme enregistrer(UUID campagneId, UUID baremeId, String fonction, ModeRemuneration mode, BigDecimal montant,
                              BigDecimal transport, BigDecimal prime, BigDecimal extra, BigDecimal primeSpeciale,
                              String devise, String par) {
        if (primeSpeciale != null && (primeSpeciale.signum() < 0 || primeSpeciale.scale() > 2
                || primeSpeciale.compareTo(new BigDecimal("1000000000")) > 0)) {
            throw new IllegalArgumentException("Prime spéciale invalide.");
        }
        Campagne camp = campagnes.findById(campagneId).orElseThrow(() -> new IllegalArgumentException("Campagne introuvable."));
        if (camp.getStatut() == CampagneStatut.CLOTUREE) {
            throw new IllegalArgumentException("La campagne est clôturée : sa grille ne change plus.");
        }
        String f = fonction == null ? "" : fonction.trim().replaceAll("\\s+", " ");
        if (f.isEmpty()) {
            throw new IllegalArgumentException("Indiquez la catégorie (fonction).");
        }
        if (f.length() > 120) {
            throw new IllegalArgumentException("La catégorie est trop longue (120 caractères au plus).");
        }
        if (mode == null) {
            throw new IllegalArgumentException("Choisissez le mode de rémunération.");
        }
        boolean decompose = (mode == ModeRemuneration.JOURNALIER || mode == ModeRemuneration.FORFAIT)
                && (transport != null || prime != null || extra != null && extra.signum() > 0);
        if (decompose) {
            for (BigDecimal v : new BigDecimal[]{transport, prime, extra}) {
                if (v != null && (v.signum() < 0 || v.scale() > 2 || v.compareTo(new BigDecimal("1000000000")) > 0)) {
                    throw new IllegalArgumentException("Transport, prime ou extra invalide.");
                }
            }
            extra = extra == null || extra.signum() == 0 ? null : extra;
            montant = (transport == null ? BigDecimal.ZERO : transport).add(prime == null ? BigDecimal.ZERO : prime)
                    .add(extra == null ? BigDecimal.ZERO : extra);
        } else {
            transport = null;
            prime = null;
            extra = null;
        }
        if (montant == null || montant.signum() <= 0) {
            throw new IllegalArgumentException(decompose ? "Transport + prime + extra doit être positif." : "Le montant doit être positif.");
        }
        if (montant.compareTo(new BigDecimal("1000000000")) > 0 || montant.scale() > 2) {
            throw new IllegalArgumentException("Montant invalide.");
        }
        String dv = devise == null ? "CDF" : devise.trim().toUpperCase(Locale.ROOT);
        if (!ContratService.DEVISES.contains(dv)) {
            throw new IllegalArgumentException("Devise : CDF ou USD.");
        }
        Bareme b = baremeId == null ? new Bareme(camp)
                : repository.findById(baremeId).filter(x -> x.getCampagne().getId().equals(campagneId))
                .orElseThrow(() -> new IllegalArgumentException("Ligne de grille introuvable."));
        Optional<Bareme> meme = trouver(campagneId, f);
        if (meme.isPresent() && !meme.get().getId().equals(b.getId())) {
            throw new IllegalArgumentException("La catégorie « " + meme.get().getFonction() + " » est déjà dans la grille.");
        }
        b.setFonction(f);
        b.setMode(mode);
        b.setMontant(montant);
        b.setTransport(transport);
        b.setPrime(prime);
        b.setExtra(extra);
        b.setPrimeSpeciale(primeSpeciale == null || primeSpeciale.signum() == 0 ? null : primeSpeciale);
        b.setDevise(dv);
        b.setMajLe(Instant.now());
        b.setMajPar(par);
        return repository.save(b);
    }

    @Transactional
    public void supprimer(UUID campagneId, UUID baremeId) {
        Bareme b = repository.findById(baremeId).filter(x -> x.getCampagne().getId().equals(campagneId))
                .orElseThrow(() -> new IllegalArgumentException("Ligne de grille introuvable."));
        if (b.getCampagne().getStatut() == CampagneStatut.CLOTUREE) {
            throw new IllegalArgumentException("La campagne est clôturée : sa grille ne change plus.");
        }
        repository.delete(b);
    }
}
