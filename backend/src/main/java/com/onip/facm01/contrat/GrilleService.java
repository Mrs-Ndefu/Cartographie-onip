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

    /** Sans accents, tirets ni apostrophes : « Chef d'équipe » = « chef equipe ». */
    private static String souple(String s) {
        String n = java.text.Normalizer.normalize(cle(s), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("[^a-z0-9]+", " ").trim();
    }

    /**
     * Catégorie de la grille qui correspond au rôle d'une personne (Agent recenseur ou Agent,
     * Chef d'équipe, Superviseur, Super-superviseur) ; null s'il n'y en a pas.
     */
    public static String categoriePourRole(java.util.Collection<String> categories, com.onip.facm01.agent.AgentRole role) {
        if (role == null || categories == null) {
            return null;
        }
        List<String> noms = switch (role) {
            case AGENT -> List.of("agent recenseur", "agent", "agents", "recenseur");
            case CHEF_EQUIPE -> List.of("chef d equipe", "chef equipe", "chefs d equipe", "chef");
            case SUPERVISEUR -> List.of("superviseur", "superviseurs");
            case SUPER_SUPERVISEUR -> List.of("super superviseur", "super superviseurs");
            default -> List.of();
        };
        for (String n : noms) {
            for (String c : categories) {
                if (souple(c).equals(n)) {
                    return c;
                }
            }
        }
        return null;
    }

    /** Nom de catégorie donné d'office selon le rôle quand la grille n'en a pas encore ; null pour les autres rôles. */
    public static String categorieParDefaut(com.onip.facm01.agent.AgentRole role) {
        if (role == null) {
            return null;
        }
        return switch (role) {
            case AGENT -> "Agent recenseur";
            case CHEF_EQUIPE -> "Chef d'équipe";
            case SUPERVISEUR -> "Superviseur";
            case SUPER_SUPERVISEUR -> "Super superviseur";
            default -> null;
        };
    }

    /** Catégorie à l'affectation : celle de la grille qui correspond au rôle, sinon le nom par défaut du rôle. */
    public static String categorieAffectation(java.util.Collection<String> categories, com.onip.facm01.agent.AgentRole role) {
        String c = categoriePourRole(categories, role);
        return c != null ? c : categorieParDefaut(role);
    }

    /**
     * Membres sans catégorie, ou portant encore le nom par défaut de leur rôle absent de la grille :
     * celle de leur rôle dans la grille (ou le nom par défaut). Un choix fait à la main n'est pas touché.
     */
    @Transactional
    public int remplirSelonRole(UUID campagneId) {
        List<String> cats = repository.findByCampagne_IdOrderByFonctionAsc(campagneId).stream().map(Bareme::getFonction).toList();
        java.util.Set<String> cles = cats.stream().map(GrilleService::cle).collect(java.util.stream.Collectors.toSet());
        int n = 0;
        for (com.onip.facm01.campagne.CampagneMembre m : membres.findByCampagne_Id(campagneId)) {
            com.onip.facm01.agent.AgentRole role = m.getAgent().getRole();
            String actuelle = m.getCategorie();
            boolean auto = actuelle == null
                    || (!cles.contains(cle(actuelle)) && categorieParDefaut(role) != null && cle(actuelle).equals(cle(categorieParDefaut(role))));
            if (!auto) {
                continue;
            }
            String c = categorieAffectation(cats, role);
            if (c != null && !c.equals(actuelle)) {
                m.setCategorie(c);
                membres.save(m);
                n++;
            }
        }
        return n;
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

    /**
     * Avec l'extra de la catégorie (journalier ou mensuel), compris dans le montant.
     * <p>
     * Une catégorie déjà dans la grille est complétée, pas refusée : un champ laissé vide garde sa
     * valeur actuelle (0 l'efface). Ainsi, ajouter seulement un extra à une catégorie garde son
     * transport, sa prime et son mode, et l'extra vaut pour toutes les personnes de la catégorie.
     */
    @Transactional
    public Bareme enregistrer(UUID campagneId, UUID baremeId, String fonction, ModeRemuneration mode, BigDecimal montant,
                              BigDecimal transport, BigDecimal prime, BigDecimal extra, String devise, String par) {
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
        Bareme existant = baremeId != null
                ? repository.findById(baremeId).filter(x -> x.getCampagne().getId().equals(campagneId))
                .orElseThrow(() -> new IllegalArgumentException("Ligne de grille introuvable."))
                : trouver(campagneId, f).orElse(null);
        boolean seulExtra = transport == null && prime == null && montant == null;
        if (existant != null && baremeId == null && !seulExtra) {
            throw new IllegalArgumentException("La catégorie « " + existant.getFonction() + " » est déjà dans la grille : "
                    + "modifiez-la avec le crayon, ou saisissez seulement l'extra pour l'ajouter à cette catégorie.");
        }
        if (existant != null) {
            // Seul l'extra (ou rien) est saisi : la catégorie garde son mode et ses montants.
            if (seulExtra) {
                mode = existant.getMode();
            }
            if (mode == existant.getMode()) {
                transport = transport == null ? existant.getTransport() : transport;
                prime = prime == null ? existant.getPrime() : prime;
                extra = extra == null ? existant.getExtra() : extra;
                if (montant == null && existant.getTransport() == null && existant.getPrime() == null) {
                    // Montant seul (sans transport ni prime) : c'est la base, l'extra s'y ajoute.
                    montant = existant.getExtra() == null ? existant.getMontant() : existant.getMontant().subtract(existant.getExtra());
                }
            }
            if (devise == null || devise.isBlank()) {
                devise = existant.getDevise();
            }
        }
        if (mode == null) {
            throw new IllegalArgumentException("Choisissez le mode de rémunération.");
        }
        boolean parties = mode == ModeRemuneration.JOURNALIER || mode == ModeRemuneration.FORFAIT;
        if (!parties && extra != null && extra.signum() > 0) {
            throw new IllegalArgumentException("L'extra s'ajoute aux catégories payées par jour ou par mois, pas au mode « "
                    + mode.label() + " ».");
        }
        boolean decompose = parties && (transport != null || prime != null || extra != null && extra.signum() > 0);
        if (decompose) {
            for (BigDecimal v : new BigDecimal[]{transport, prime, extra}) {
                if (v != null && (v.signum() < 0 || v.scale() > 2 || v.compareTo(new BigDecimal("1000000000")) > 0)) {
                    throw new IllegalArgumentException("Transport, prime ou extra invalide.");
                }
            }
            transport = transport == null || transport.signum() == 0 ? null : transport;
            prime = prime == null || prime.signum() == 0 ? null : prime;
            extra = extra == null || extra.signum() == 0 ? null : extra;
            BigDecimal base = transport == null && prime == null && montant != null ? montant
                    : (transport == null ? BigDecimal.ZERO : transport).add(prime == null ? BigDecimal.ZERO : prime);
            montant = base.add(extra == null ? BigDecimal.ZERO : extra);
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
        Bareme b = existant == null ? new Bareme(camp) : existant;
        Optional<Bareme> meme = trouver(campagneId, f);
        if (meme.isPresent() && b.getId() != null && !meme.get().getId().equals(b.getId())) {
            throw new IllegalArgumentException("La catégorie « " + meme.get().getFonction() + " » est déjà dans la grille.");
        }
        b.setFonction(f);
        b.setMode(mode);
        b.setMontant(montant);
        b.setTransport(transport);
        b.setPrime(prime);
        b.setExtra(extra);
        b.setDevise(dv);
        b.setMajLe(Instant.now());
        b.setMajPar(par);
        Bareme enregistre = repository.save(b);
        remplirSelonRole(campagneId);
        return enregistre;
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
