package com.onip.facm01.config;

import com.onip.facm01.agent.AccountGuard;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Administrateurs et super admins (sauf le principal) en lecture seule sur le tableau de bord : ils
 * voient tout mais ne modifient rien, sauf les comptes (registre des agents : création et
 * correction), les zones et territoires (création, quartiers, sites), la partie ressources humaines (dossiers,
 * import, contrats, affectations ; sans les montants, cf. AccountGuard#adminSansChiffres), leur
 * profil et leurs notifications. Les campagnes, les zones et les foyers sont
 * gérés par le DGA Tech. Ce filtre passe après Spring Security (rôles déjà connus) et refuse toute
 * écriture, ainsi que l'ouverture des formulaires de saisie.
 */
@Component
public class LectureSeuleFilter extends OncePerRequestFilter {

    private static final Pattern AUTORISES = Pattern.compile(
            "^/dashboard/(agents|profile|notifications|parametres/apk|zones|personnel|contrats|affectations|acces-chiffres)(/.*)?$"
            // Équipe d'une campagne : l'administrateur l'affecte (ajout, retrait, zone, catégorie, objectif).
            + "|^/dashboard/campagnes/[^/]+/(membres(/.*)?|equipes/zone)$");
    /** Saisie des montants, ouverte quand l'accès aux montants a été approuvé (cf. AccesChiffresService). */
    private static final Pattern MONTANTS = Pattern.compile(
            "^/dashboard/(campagnes/[^/]+/grille(/.*)?|presences/[^/]+/prime-speciale)$");
    private static final Pattern FORMULAIRES = Pattern.compile(
            "^/dashboard/(.*/(new|edit|edit-form|renouveler|import)|zones/[^/]+/quartiers)$");

    private final AccountGuard accountGuard;

    public LectureSeuleFilter(AccountGuard accountGuard) {
        this.accountGuard = accountGuard;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = chemin(request);
        return !p.startsWith("/dashboard/") || AUTORISES.matcher(p).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String methode = request.getMethod();
        boolean lecture = "GET".equals(methode) || "HEAD".equals(methode) || "OPTIONS".equals(methode);
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (MONTANTS.matcher(chemin(request)).matches() && auth != null && accountGuard.accesChiffresAccorde(auth.getName())) {
            chain.doFilter(request, response);
            return;
        }
        if ((!lecture || FORMULAIRES.matcher(chemin(request)).matches())
                && accountGuard.lectureSeule(SecurityContextHolder.getContext().getAuthentication())) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN,
                    "Lecture seule : l'administrateur consulte, mais ne modifie que les comptes.");
            return;
        }
        chain.doFilter(request, response);
    }

    private static String chemin(HttpServletRequest request) {
        String p = request.getRequestURI();
        String ctx = request.getContextPath();
        return ctx != null && !ctx.isEmpty() && p.startsWith(ctx) ? p.substring(ctx.length()) : p;
    }
}
