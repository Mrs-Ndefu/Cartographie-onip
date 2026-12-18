package com.onip.facm01.auth;

import com.onip.facm01.agent.MobileAppTracker;
import jakarta.servlet.http.HttpServletRequest;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.dto.AgentDto;
import com.onip.facm01.auth.dto.LoginRequest;
import com.onip.facm01.auth.dto.LoginResponse;
import com.onip.facm01.security.JwtService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final AgentRepository agentRepository;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;

    private final MobileAppTracker mobileAppTracker;

    public AuthController(AuthenticationManager authenticationManager, AgentRepository agentRepository,
                          JwtService jwtService, PasswordEncoder passwordEncoder, MobileAppTracker mobileAppTracker) {
        this.mobileAppTracker = mobileAppTracker;
        this.authenticationManager = authenticationManager;
        this.agentRepository = agentRepository;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username(), request.password()));
        } catch (DisabledException e) {
            // Compte bloqué : 403 (l'app affiche "compte bloqué"), mais seulement si le mot de passe
            // est le bon — sinon on ne révèle rien de plus qu'un mauvais identifiant.
            boolean rightPassword = agentRepository.findByLogin(request.username())
                    .map(a -> passwordEncoder.matches(request.password(), a.getPasswordHash()))
                    .orElse(false);
            return ResponseEntity.status(rightPassword ? HttpStatus.FORBIDDEN : HttpStatus.UNAUTHORIZED).build();
        } catch (AuthenticationException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        Agent agent = agentRepository.findByLogin(request.username())
                .orElseThrow(() -> new IllegalStateException("Agent introuvable après authentification"));

        mobileAppTracker.record(agent.getId(), httpRequest);
        String token = jwtService.generateToken(agent.getId(), agent.getUsername(), agent.getRole().name());
        return ResponseEntity.ok(new LoginResponse(token, jwtService.getExpirationMinutes(), AgentDto.from(agent)));
    }
}
