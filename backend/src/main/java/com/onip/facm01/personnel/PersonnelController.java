package com.onip.facm01.personnel;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

// Dossiers du personnel (SIRH). Consultation : RH, administrateurs, Direction générale et
// super-superviseur ; création, modification, import, pièces et liaison aux comptes : RH et
// administrateurs seulement (cf. SecurityConfig, AgentRole.canManagePersonnel).
@Controller
@RequestMapping("/dashboard/personnel")
public class PersonnelController {

    private final PersonnelService service;
    private final PersonnelImportService importService;
    private final AgentRepository agentRepository;
    private final com.onip.facm01.contrat.ContratService contrats;
    private final com.onip.facm01.agent.StaffMemberRepository staffMembers;
    private final com.onip.facm01.paie.PaieService paie;
    private final com.onip.facm01.conge.CongeService conges;
    private final com.onip.facm01.agent.AccountGuard accountGuard;

    public PersonnelController(PersonnelService service, PersonnelImportService importService, AgentRepository agentRepository,
                               com.onip.facm01.contrat.ContratService contrats,
                               com.onip.facm01.agent.StaffMemberRepository staffMembers,
                               com.onip.facm01.paie.PaieService paie, com.onip.facm01.conge.CongeService conges,
                               com.onip.facm01.agent.AccountGuard accountGuard) {
        this.accountGuard = accountGuard;
        this.contrats = contrats;
        this.staffMembers = staffMembers;
        this.paie = paie;
        this.conges = conges;
        this.service = service;
        this.importService = importService;
        this.agentRepository = agentRepository;
    }

    private Agent viewer(Authentication auth, Model model) {
        Agent agent = agentRepository.findByUsername(auth.getName()).orElseThrow();
        if (!agent.getRole().canViewPersonnel()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        model.addAttribute("currentAgent", AgentDto.from(agent));
        model.addAttribute("peutGerer", agent.getRole().canManagePersonnel());
        return agent;
    }

    private Dossier dossier(UUID id) {
        try {
            return service.get(id);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping
    public String liste(@RequestParam(required = false) String q, @RequestParam(required = false) TypePersonnel type,
                        @RequestParam(required = false) StatutPersonnel statut, @RequestParam(required = false) String compte,
                        @RequestParam(required = false) String campagne,
                        @RequestParam(defaultValue = "0") int page, Authentication auth, Model model) {
        viewer(auth, model);
        model.addAttribute("resultat", service.rechercher(q, type, statut, compte, campagne, page));
        model.addAttribute("effectifs", service.effectifs());
        model.addAttribute("comptesSansDossier", service.comptesSansDossier().size());
        model.addAttribute("q", q == null ? "" : q);
        model.addAttribute("type", type);
        model.addAttribute("statut", statut);
        model.addAttribute("compte", compte == null ? "" : compte);
        model.addAttribute("campagne", campagne == null ? "" : campagne);
        model.addAttribute("types", TypePersonnel.values());
        model.addAttribute("grades", PersonnelService.GRADES_ONIP);
        model.addAttribute("statuts", StatutPersonnel.values());
        return "personnel";
    }

    @GetMapping("/new")
    public String nouveau(Authentication auth, Model model) {
        viewer(auth, model);
        return formulaire(model, PersonnelService.Formulaire.vide(), null);
    }

    private String formulaire(Model model, PersonnelService.Formulaire f, Dossier d) {
        model.addAttribute("f", f);
        model.addAttribute("dossier", d);
        model.addAttribute("types", TypePersonnel.values());
        model.addAttribute("grades", PersonnelService.GRADES_ONIP);
        model.addAttribute("statuts", StatutPersonnel.values());
        model.addAttribute("etatsCivils", PersonnelService.ETATS_CIVILS);
        return "personnel-form";
    }

    @PostMapping
    public String creer(@ModelAttribute("f") PersonnelService.Formulaire f, BindingResult binding,
                        Authentication auth, Model model, RedirectAttributes ra) {
        viewer(auth, model);
        if (binding.hasErrors()) {
            model.addAttribute("error", "Vérifiez les dates et le nombre d'enfants.");
            return formulaire(model, f, null);
        }
        try {
            Dossier d = service.creer(f, auth.getName());
            ra.addFlashAttribute("success", "Dossier créé : " + d.getNomComplet() + " (" + d.getMatricule() + ").");
            return "redirect:/dashboard/personnel/" + d.getId();
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            return formulaire(model, f, null);
        }
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable UUID id, Authentication auth, Model model) {
        viewer(auth, model);
        Dossier d = dossier(id);
        model.addAttribute("d", d);
        model.addAttribute("age", d.getAge(PersonnelService.today()));
        model.addAttribute("pieces", service.pieces(id));
        model.addAttribute("journal", service.journal(id));
        model.addAttribute("campagnes", service.campagnes(d));
        var lesContrats = contrats.deDossier(id);
        model.addAttribute("contrats", lesContrats);
        model.addAttribute("today", PersonnelService.today());
        // Situation actuelle : contrat en cours et sa campagne (catégorie, lieu et rémunération de la grille).
        var enCours = lesContrats.stream()
                .filter(c -> c.statut(PersonnelService.today()) == com.onip.facm01.contrat.StatutContrat.EN_COURS).findFirst().orElse(null);
        model.addAttribute("contratEnCours", enCours);
        model.addAttribute("affectationsEnCours", contrats.campagnesActuelles(d));
        model.addAttribute("categories", CategoriePiece.values());
        model.addAttribute("conges", conges.deDossier(id));
        model.addAttribute("profil", paie.profil(id));
        model.addAttribute("modesPaiement", com.onip.facm01.paie.ProfilPaie.MODES);
        model.addAttribute("operateursMobile", com.onip.facm01.paie.ProfilPaie.OPERATEURS_MOBILE);
        model.addAttribute("devises", com.onip.facm01.paie.PaieService.DEVISES);
        Agent lecteur = agentRepository.findByUsername(auth.getName()).orElseThrow();
        boolean voitPaie = accountGuard.voitPaie(lecteur);
        model.addAttribute("voitPaie", voitPaie);
        if (voitPaie) {
            model.addAttribute("historiquePaie", paie.historique(id));
        }
        if (Boolean.TRUE.equals(model.getAttribute("peutGerer")) && d.getAgent() == null) {
            model.addAttribute("comptesLiables", service.comptesLiables(d));
        }
        return "personnel-detail";
    }

    @PostMapping("/{id}/paie")
    public String profilPaie(@PathVariable UUID id, @RequestParam(required = false) String salaireBase,
                             @RequestParam(required = false) String devise, @RequestParam(required = false) String mode,
                             @RequestParam(required = false) String operateur, @RequestParam(required = false) String numero,
                             Authentication auth, Model model, RedirectAttributes ra) {
        viewer(auth, model);
        if (!Boolean.TRUE.equals(model.getAttribute("peutGerer"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        dossier(id);
        try {
            java.math.BigDecimal salaire = salaireBase == null || salaireBase.isBlank() ? null
                    : new java.math.BigDecimal(salaireBase.replaceAll("[\\s\u00a0\u202f]", "").replace(',', '.'));
            // Administrateur et super admin non principal : moyen de paiement seulement ; le salaire
            // (champ réservé à qui de droit) reste celui déjà enregistré.
            if (accountGuard.adminSansChiffres(agentRepository.findByUsername(auth.getName()).orElseThrow())) {
                com.onip.facm01.paie.ProfilPaie actuel = paie.profil(id);
                salaire = actuel == null ? null : actuel.getSalaireBase();
                devise = actuel == null ? null : actuel.getDeviseSalaire();
            }
            paie.enregistrerProfil(id, salaire, devise, mode, operateur, numero, auth.getName());
            service.noter(id, auth.getName(), "Profil de paie mis à jour");
            ra.addFlashAttribute("success", "Profil de paie enregistré.");
        } catch (NumberFormatException e) {
            ra.addFlashAttribute("error", "Salaire de base invalide.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/personnel/" + id + "#paie";
    }

    @GetMapping("/{id}/edit")
    public String edition(@PathVariable UUID id, Authentication auth, Model model) {
        viewer(auth, model);
        Dossier d = dossier(id);
        return formulaire(model, PersonnelService.Formulaire.de(d), d);
    }

    @PostMapping("/{id}/edit")
    public String modifier(@PathVariable UUID id, @ModelAttribute("f") PersonnelService.Formulaire f, BindingResult binding,
                           Authentication auth, Model model, RedirectAttributes ra) {
        viewer(auth, model);
        Dossier d = dossier(id);
        if (binding.hasErrors()) {
            model.addAttribute("error", "Vérifiez les dates et le nombre d'enfants.");
            return formulaire(model, f, d);
        }
        try {
            service.modifier(id, f, auth.getName());
            ra.addFlashAttribute("success", "Dossier enregistré.");
            return "redirect:/dashboard/personnel/" + id;
        } catch (IllegalArgumentException e) {
            model.addAttribute("error", e.getMessage());
            return formulaire(model, f, d);
        }
    }

    @PostMapping("/{id}/compte")
    public String lier(@PathVariable UUID id, @RequestParam(required = false) UUID agent, Authentication auth, RedirectAttributes ra) {
        dossier(id);
        try {
            if (agent == null) {
                throw new IllegalArgumentException("Choisissez un compte.");
            }
            service.lier(id, agent, auth.getName());
            ra.addFlashAttribute("success", "Dossier lié au compte.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/personnel/" + id;
    }

    @PostMapping("/{id}/compte/delier")
    public String delier(@PathVariable UUID id, Authentication auth, RedirectAttributes ra) {
        dossier(id);
        service.delier(id, auth.getName());
        ra.addFlashAttribute("success", "Le dossier n'est plus lié à ce compte (le compte lui-même n'est pas modifié).");
        return "redirect:/dashboard/personnel/" + id;
    }

    @PostMapping("/lier-comptes")
    public String lierTout(Authentication auth, RedirectAttributes ra) {
        int n = service.lierAutomatiquement(auth.getName());
        ra.addFlashAttribute("success", n == 0 ? "Aucune nouvelle correspondance certaine entre dossiers et comptes."
                : n + " dossier(s) lié(s) à leur compte.");
        return "redirect:/dashboard/personnel";
    }

    @PostMapping("/{id}/pieces")
    public String ajouterPiece(@PathVariable UUID id, @RequestParam(required = false) CategoriePiece categorie,
                               @RequestParam(required = false) MultipartFile fichier, Authentication auth, RedirectAttributes ra) {
        dossier(id);
        try {
            service.ajouterPiece(id, categorie, fichier, auth.getName());
            ra.addFlashAttribute("success", "Pièce ajoutée au dossier.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/personnel/" + id + "#pieces";
    }

    @PostMapping("/{id}/pieces/{pieceId}/supprimer")
    public String supprimerPiece(@PathVariable UUID id, @PathVariable UUID pieceId, Authentication auth, RedirectAttributes ra) {
        try {
            service.supprimerPiece(id, pieceId, auth.getName());
            ra.addFlashAttribute("success", "Pièce supprimée.");
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/personnel/" + id + "#pieces";
    }

    // Téléchargement toujours en pièce jointe (jamais affiché dans la page) et sans deviner le type.
    @GetMapping("/{id}/pieces/{pieceId}")
    public ResponseEntity<byte[]> piece(@PathVariable UUID id, @PathVariable UUID pieceId, Authentication auth, Model model) {
        viewer(auth, model);
        PieceJointe p;
        try {
            p = service.piece(id, pieceId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(p.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(p.getNomFichier(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(p.getContenu());
    }

    @GetMapping("/import")
    public String importPage(Authentication auth, Model model) {
        Agent viewer = viewer(auth, model);
        model.addAttribute("staffCount", staffMembers.count());
        model.addAttribute("rolesCreables", viewer.getRole().rolesCreablesDepuisLaListe().stream()
                .sorted().map(com.onip.facm01.agent.AgentRole::label).toList());
        // Compte hors fichier (nouvelle recrue, renfort…) : rôles proposés dans le formulaire.
        model.addAttribute("rolesHorsFichier", accountGuard.canCreateOutsideStaffFile(viewer)
                ? viewer.getRole().rolesCreablesDepuisLaListe().stream().sorted().toList() : java.util.List.of());
        return "personnel-import";
    }

    @GetMapping("/modele.xlsx")
    public ResponseEntity<byte[]> modele() {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("modele-dossiers-personnel.xlsx").build().toString())
                .body(importService.modele());
    }

    @PostMapping("/import")
    public String importer(@RequestParam(required = false) MultipartFile fichier, Authentication auth, RedirectAttributes ra) {
        try {
            PersonnelImportService.Rapport r = importService.importer(fichier, auth.getName());
            ra.addFlashAttribute("success", "Import terminé : " + r.crees() + " dossier(s) créé(s), " + r.misAJour()
                    + " mis à jour, " + r.lies() + " lié(s) à leur compte.");
            return "redirect:/dashboard/personnel";
        } catch (PersonnelImportService.ImportRefuse e) {
            ra.addFlashAttribute("error", e.getMessage());
            ra.addFlashAttribute("erreurs", e.getErreurs());
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/dashboard/personnel/import";
    }
}
