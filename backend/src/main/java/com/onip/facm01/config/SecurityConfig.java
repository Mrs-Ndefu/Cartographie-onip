package com.onip.facm01.config;

import com.onip.facm01.security.JwtAuthFilter;
import com.onip.facm01.security.JwtService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            org.springframework.core.env.Environment env) {
        CorsConfiguration configuration = new CorsConfiguration();
        String origins = env.getProperty("app.cors.allowed-origins", "http://localhost:5173");
        configuration.setAllowedOrigins(List.of(origins.split(",")));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    @Order(1)
    public SecurityFilterChain apiFilterChain(HttpSecurity http, JwtService jwtService) throws Exception {
        http
                .securityMatcher("/api/**")
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**").permitAll()
                        // SUPER_SUPERVISEUR (consultation seule) : peut gérer son propre profil, mais
                        // aucune autre écriture par l'API (synchronisation, photos, suppressions...).
                        .requestMatchers("/api/me", "/api/me/**").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/**").access(notReadOnly())
                        .requestMatchers(HttpMethod.PUT, "/api/**").access(notReadOnly())
                        .requestMatchers(HttpMethod.PATCH, "/api/**").access(notReadOnly())
                        .requestMatchers(HttpMethod.DELETE, "/api/**").access(notReadOnly())
                        .anyRequest().authenticated())
                .addFilterBefore(new JwtAuthFilter(jwtService), UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint(
                        (req, res, ex) -> res.sendError(401, "Non authentifié")));
        return http.build();
    }

    private static AuthorizationManager<RequestAuthorizationContext> notReadOnly() {
        return (authentication, context) -> new AuthorizationDecision(authentication.get().isAuthenticated()
                && !(authentication.get() instanceof AnonymousAuthenticationToken)
                && authentication.get().getAuthorities().stream()
                .noneMatch(a -> a.getAuthority().equals("ROLE_SUPER_SUPERVISEUR")));
    }

    @Bean
    @Order(2)
    public SecurityFilterChain dashboardFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/dashboard/**", "/login")
                // Droits par rôle (cf. AgentRole) :
                // - SUPER_ADMIN : tous les droits de l'ADMIN, plus la gestion des comptes
                //   admin-tier (cf. AgentRole.canBeManagedBy).
                // - ADMIN : tout, dont retirer/restaurer un ménage et définir les zones.
                // - SUPER_SUPERVISEUR : voit les opérations (toutes zones), en lecture seule : n'apparaît
                //   que sur des règles GET, plus son propre profil ; ni RH (registre des agents compris),
                //   ni temps de travail, ni paie.
                // - SUPERVISEUR : voit et restaure les ménages, modifie les incomplets de son équipe ; gère les chefs d'équipe
                //   qui lui sont affectés ; seul à voir l'historique de ses agents.
                // - CHEF_EQUIPE : rôle structurel, pas d'accès aux ménages — seulement "Gérer les
                //   agents" (crée/gère les AGENT qui lui sont affectés) et son profil.
                // - DIRECTION_GENERALE : la page de statistiques, et les fiches des foyers (et leurs
                //   photos) en lecture, ouvertes depuis la liste des foyers de cette page ; congés, paie
                //   (états validés seulement) et rapports en lecture ; pas de dossiers du personnel, contrats ni affectations.
                // - GESTIONNAIRE_RH : dossiers du personnel, contrats, congés, préparation et validation de la paie ;
                //   consulte l'accueil, les campagnes et les présences.
                // - DGA_FINANCES (« DGA Finances et RH », GESTIONNAIRE_RH étant l'ancien nom) : personnel,
                //   contrats, congés, paie (préparation, validation, rejet, retenues) ; comme la Direction
                //   générale, la page de statistiques (fiches des foyers en lecture).
                // - DGA_TECH : toutes les campagnes (création, équipe), zones et foyers, montants de la
                //   grille, prime spéciale des présences ; prépare et soumet la paie ; consulte les statistiques et, en lecture seule, la partie
                //   ressources humaines (dossiers, contrats, affectations, congés).
                // - ADMIN et SUPER_ADMIN (sauf le principal) : lecture seule hors gestion des comptes,
                //   imposée par LectureSeuleFilter (les règles ci-dessous les gardent pour le principal).
                // - AGENT : pas d'accès au tableau de bord web (app terrain uniquement).
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/login").permitAll()
                        // Contours de la carte : chiffres agrégés par zone, aussi pour la carte de la
                        // page Statistiques de la Direction générale.
                        .requestMatchers(HttpMethod.GET, "/dashboard/boundaries/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR", "SUPERVISEUR", "DIRECTION_GENERALE", "DGA_FINANCES", "GESTIONNAIRE_RH", "DGA_TECH")
                        .requestMatchers(HttpMethod.GET, "/dashboard/stats", "/dashboard/stats/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR", "SUPERVISEUR", "DIRECTION_GENERALE", "DGA_FINANCES", "GESTIONNAIRE_RH", "DGA_TECH")
                        .requestMatchers(HttpMethod.GET, "/dashboard/households/*", "/dashboard/households/*/photo/*")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR", "SUPERVISEUR", "DIRECTION_GENERALE", "DGA_FINANCES", "GESTIONNAIRE_RH", "DGA_TECH")
                        // Paie : validation, rejet et paiement par la DGA Finances seule ; préparation et
                        // soumission par le DGA Tech ou la DGA Finances (et le principal) ; lecture par la Direction générale.
                        .requestMatchers(HttpMethod.POST, "/dashboard/paie/*/valider", "/dashboard/paie/*/rejeter", "/dashboard/paie/*/payer")
                        .hasAnyRole("DGA_FINANCES", "GESTIONNAIRE_RH")
                        .requestMatchers(HttpMethod.POST, "/dashboard/paie/retenues", "/dashboard/paie/retenues/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "DGA_FINANCES", "GESTIONNAIRE_RH")
                        .requestMatchers(HttpMethod.POST, "/dashboard/paie", "/dashboard/paie/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "DGA_TECH", "DGA_FINANCES", "GESTIONNAIRE_RH")
                        .requestMatchers(HttpMethod.GET, "/dashboard/paie", "/dashboard/paie/**", "/dashboard/rapports", "/dashboard/rapports/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES", "DIRECTION_GENERALE", "DGA_TECH")
                        // Congés et permissions : comme les dossiers du personnel.
                        .requestMatchers("/dashboard/conges/new")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES")
                        .requestMatchers(HttpMethod.POST, "/dashboard/conges", "/dashboard/conges/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES")
                        .requestMatchers(HttpMethod.GET, "/dashboard/conges", "/dashboard/conges/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DIRECTION_GENERALE", "DGA_FINANCES", "DGA_TECH")
                        // Dossiers du personnel (SIRH) : gestion par les RH et les administrateurs,
                        // consultation en lecture seule pour le DGA Tech (ni la Direction générale, ni le
                        // super-superviseur : pas de partie ressources humaines).
                        .requestMatchers("/dashboard/personnel/new", "/dashboard/personnel/*/edit",
                                "/dashboard/personnel/import", "/dashboard/personnel/modele.xlsx")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES")
                        .requestMatchers(HttpMethod.POST, "/dashboard/personnel", "/dashboard/personnel/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES")
                        .requestMatchers(HttpMethod.GET, "/dashboard/personnel", "/dashboard/personnel/*", "/dashboard/personnel/*/pieces/*")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES", "DGA_TECH")
                        // Contrats et affectations : mêmes droits que les dossiers du personnel.
                        .requestMatchers("/dashboard/contrats/new", "/dashboard/contrats/*/edit", "/dashboard/contrats/*/renouveler")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES")
                        .requestMatchers(HttpMethod.POST, "/dashboard/contrats", "/dashboard/contrats/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES")
                        .requestMatchers(HttpMethod.GET, "/dashboard/contrats", "/dashboard/contrats/*", "/dashboard/contrats/*/imprimer",
                                "/dashboard/affectations")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES", "DGA_TECH")
                        // Campagnes : création, modification, démarrage, clôture et équipe réservés à
                        // l'ADMIN et au SUPER_ADMIN ; consultation pour tous les rôles du web (le
                        // superviseur et le chef d'équipe : leurs campagnes, cf. CampagneService).
                        .requestMatchers("/dashboard/campagnes/new", "/dashboard/campagnes/*/edit")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "DGA_TECH")
                        // Grille de rémunération d'une campagne : DGA Tech, DGA Finances et RH, super admin principal (cf. AccountGuard.peutSaisirMontants).
                        .requestMatchers(HttpMethod.POST, "/dashboard/campagnes/*/grille", "/dashboard/campagnes/*/grille/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES", "DGA_TECH")
                        // Rémunération des agents d'une campagne (paiement journalier) : comme la paie.
                        .requestMatchers(HttpMethod.GET, "/dashboard/campagnes/*/remuneration", "/dashboard/campagnes/*/remuneration/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES", "DIRECTION_GENERALE", "DGA_TECH")
                        .requestMatchers(HttpMethod.POST, "/dashboard/campagnes", "/dashboard/campagnes/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "DGA_TECH")
                        .requestMatchers(HttpMethod.GET, "/dashboard/campagnes", "/dashboard/campagnes/*")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR", "SUPERVISEUR", "CHEF_EQUIPE", "DIRECTION_GENERALE", "GESTIONNAIRE_RH", "DGA_FINANCES", "DGA_TECH")
                        // Accueil du tableau de bord (SIRH) : tous les rôles du tableau de bord web.
                        .requestMatchers(HttpMethod.GET, "/dashboard/accueil")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR", "SUPERVISEUR", "CHEF_EQUIPE", "DIRECTION_GENERALE", "GESTIONNAIRE_RH", "DGA_FINANCES", "DGA_TECH")
                        // Présences des agents (lecture seule, périmètre filtré par AttendanceService) ; pas le
                        // super-superviseur (pas de temps de travail).
                        // Prime spéciale d'un jour de présence : cochée par le DGA Tech.
                        .requestMatchers(HttpMethod.POST, "/dashboard/presences/*/prime-speciale")
                        .hasAnyRole("DGA_TECH", "DGA_FINANCES", "GESTIONNAIRE_RH", "SUPER_ADMIN", "ADMIN")
                        // Demandes d'accès aux montants : l'administrateur et le super admin demandent, le DGA
                        // Tech et la DGA Finances et RH répondent (cf. AccesChiffresController, qui vérifie).
                        .requestMatchers("/dashboard/acces-chiffres", "/dashboard/acces-chiffres/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "DGA_TECH", "DGA_FINANCES", "GESTIONNAIRE_RH")
                        .requestMatchers(HttpMethod.GET, "/dashboard/presences", "/dashboard/presences/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "CHEF_EQUIPE", "DIRECTION_GENERALE", "GESTIONNAIRE_RH", "DGA_FINANCES", "DGA_TECH")
                        // APK de l'application mobile (Paramètres) : administrateurs et super admins.
                        .requestMatchers(HttpMethod.POST, "/dashboard/parametres/apk", "/dashboard/parametres/apk/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN")
                        // Paramètres (APK, tablettes à mettre à jour) : administrateurs et super admins seulement.
                        .requestMatchers(HttpMethod.GET, "/dashboard/parametres")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN")
                        .requestMatchers("/dashboard/profile", "/dashboard/profile/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR", "SUPERVISEUR", "CHEF_EQUIPE", "DIRECTION_GENERALE", "GESTIONNAIRE_RH", "DGA_FINANCES", "DGA_TECH")
                        // Notifications du compte connecté (chacun ne voit que les siennes, cf. NotificationService).
                        .requestMatchers("/dashboard/notifications/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR", "SUPERVISEUR", "CHEF_EQUIPE", "DIRECTION_GENERALE", "GESTIONNAIRE_RH", "DGA_FINANCES", "DGA_TECH")
                        // Suppression définitive : super admin principal seul (contrôlé dans PurgeController).
                        .requestMatchers(HttpMethod.POST, "/dashboard/households/*/delete", "/dashboard/sites/*/delete")
                        .hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/dashboard/households/*/archive")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "DGA_TECH")
                        .requestMatchers(HttpMethod.POST, "/dashboard/households/*/restore")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "DGA_TECH")
                        .requestMatchers("/dashboard/households/*/edit", "/dashboard/households/*/edit-form")
                        // SUPERVISEUR : ménages incomplets de son équipe seulement (cf. TeamScope).
                        .hasAnyRole("ADMIN", "SUPER_ADMIN", "SUPERVISEUR", "DGA_TECH")
                        // Rotation enregistrée des photos : SUPERVISEUR sur son équipe (cf. TeamScope).
                        .requestMatchers(HttpMethod.POST, "/dashboard/households/*/photo/*/rotation")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "DGA_TECH")
                        .requestMatchers(HttpMethod.POST, "/dashboard/households/*/validate", "/dashboard/households/*/reject")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "DGA_TECH")
                        // Fiches de repérage : ADMIN et SUPERVISEUR ; ce dernier ne modifie que les
                        // fiches incomplètes de son équipe (cf. TeamScope).
                        .requestMatchers("/dashboard/sites/*/edit")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "DGA_TECH")
                        .requestMatchers(HttpMethod.POST,
                                "/dashboard/sites/*/validate", "/dashboard/sites/*/reject",
                                "/dashboard/sites/*/archive", "/dashboard/sites/*/restore")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "DGA_TECH")
                        .requestMatchers(HttpMethod.POST, "/dashboard/zones", "/dashboard/zones/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "DGA_TECH")
                        // Modifier un site importé (page Zones > Sites) : le DGA Tech (et le principal).
                        .requestMatchers("/dashboard/zones/sites/*/edit", "/dashboard/zones/sites/new", "/dashboard/zones/*/quartiers")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "DGA_TECH")
                        .requestMatchers("/dashboard/historique")
                        .hasRole("SUPERVISEUR")
                        // Historique des superviseurs et de leurs équipes : page cachée de l'ADMIN et de
                        // la Direction générale et de la DGA Finances (cf. AgentRole.canViewPerformances).
                        .requestMatchers("/dashboard/historique/superviseurs")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN", "SUPER_SUPERVISEUR", "DIRECTION_GENERALE", "DGA_FINANCES", "GESTIONNAIRE_RH", "DGA_TECH")
                        // Import du personnel et suppression d'un compte : réservés à l'ADMIN/SUPER_ADMIN,
                        // donc listés avant la règle générale sur /dashboard/agents/** (ouverte en plus
                        // au SUPERVISEUR, qui ne doit pouvoir que désactiver ses agents, pas les supprimer).
                        // Liste du personnel autorisé et création de tous ses comptes : aussi le
                        // Gestionnaire RH, limité aux comptes de terrain (cf. AgentRole.rolesCreablesDepuisLaListe).
                        // Compte hors fichier : super admin principal seul (cf. AccountGuard).
                        .requestMatchers(HttpMethod.POST, "/dashboard/agents/hors-fichier")
                        .hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/dashboard/agents/import-staff", "/dashboard/agents/create-all")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "GESTIONNAIRE_RH", "DGA_FINANCES")
                        .requestMatchers(HttpMethod.POST, "/dashboard/agents/*/delete")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/dashboard/agents/*/role", "/dashboard/agents/*/superviseur")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "CHEF_EQUIPE")
                        .requestMatchers("/dashboard/agents/*/territoire", "/dashboard/agents/*/zones")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "CHEF_EQUIPE")
                        .requestMatchers("/dashboard/agents", "/dashboard/agents/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPERVISEUR", "CHEF_EQUIPE")
                        .requestMatchers(HttpMethod.GET, "/dashboard", "/dashboard/**")
                        .hasAnyRole("SUPER_ADMIN", "ADMIN", "SUPER_SUPERVISEUR", "SUPERVISEUR", "DGA_TECH")
                        .anyRequest().denyAll())
                .formLogin(form -> form
                        .loginPage("/login")
                        // Page d'accueil selon le rôle (cf. AgentRole.homePath, même logique) : la
                        // DIRECTION_GENERALE n'a accès qu'aux statistiques, le CHEF_EQUIPE qu'à la
                        // gestion des agents, les autres rôles arrivent sur le tableau de bord.
                        .successHandler((request, response, authentication) -> {
                            // Tous les rôles arrivent sur l'accueil du tableau de bord (cf. AgentRole.homePath).
                            response.sendRedirect("/dashboard/accueil");
                        })
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/login?logout"));
        return http.build();
    }

    @Bean
    @Order(3)
    public SecurityFilterChain h2ConsoleFilterChain(HttpSecurity http) throws Exception {
        // Console H2 : uniquement active quand le profil "dev" (base embarquée) tourne.
        // Sans intérêt/inaccessible en profil normal (PostgreSQL), donc sans risque de laisser
        // la route permissive ici.
        http
                .securityMatcher("/h2-console/**")
                .csrf(csrf -> csrf.disable())
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Order(4)
    public SecurityFilterChain defaultFilterChain(HttpSecurity http) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        // /error : page vers laquelle Spring renvoie en cas d'erreur serveur. Interdite,
                        // elle transformait n'importe quelle erreur en "403 accès refusé".
                        // /download/** : page d'installation + APK de test, servis pour que les personnes
                        // sur le même réseau local puissent télécharger l'app sans compte — contenu public,
                        // pas de donnée sensible (cf. demande explicite de l'utilisateur).
                        .requestMatchers("/", "/css/**", "/js/**", "/img/**", "/download/**", "/favicon.ico", "/error").permitAll()
                        // APK publié depuis les Paramètres : téléchargement sans compte (bouton de l'accueil).
                        .requestMatchers(HttpMethod.GET, "/telecharger/**").permitAll()
                        .anyRequest().denyAll())
                .csrf(csrf -> csrf.disable());
        return http.build();
    }
}
