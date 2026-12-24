package com.onip.facm01.config;

import com.onip.facm01.agent.AccountGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Pages réservées, parmi les super admins, au super admin principal (cf.
 * AccountGuard#isSuperAdminRestreint) : partie RH, paie, rapports, historique des superviseurs,
 * grille de rémunération des campagnes. Les autres rôles gardent les droits de SecurityConfig ;
 * un super admin non principal reçoit 403, même en tapant l'adresse.
 */
@Component
public class PrincipalSeulInterceptor implements HandlerInterceptor {

    /** Adresses concernées (enregistrées dans WebConfig). */
    static final String[] CHEMINS = {
            "/dashboard/personnel", "/dashboard/personnel/**",
            "/dashboard/contrats", "/dashboard/contrats/**",
            "/dashboard/affectations", "/dashboard/affectations/**",
            "/dashboard/paie", "/dashboard/paie/**",
            "/dashboard/rapports", "/dashboard/rapports/**",
            "/dashboard/historique/superviseurs", "/dashboard/historique/superviseurs/**",
            "/dashboard/campagnes/*/grille", "/dashboard/campagnes/*/grille/**",
            "/dashboard/campagnes/*/remuneration", "/dashboard/campagnes/*/remuneration/**",
    };

    private final AccountGuard accountGuard;

    public PrincipalSeulInterceptor(AccountGuard accountGuard) {
        this.accountGuard = accountGuard;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean superAdmin = auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        if (superAdmin && !accountGuard.isPrincipalUsername(auth.getName())) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Réservé au super admin principal");
            return false;
        }
        return true;
    }
}
