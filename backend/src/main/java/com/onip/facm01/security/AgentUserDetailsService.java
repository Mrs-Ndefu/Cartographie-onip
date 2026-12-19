package com.onip.facm01.security;

import com.onip.facm01.agent.Agent;
import com.onip.facm01.agent.AgentRepository;
import com.onip.facm01.agent.AgentRole;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class AgentUserDetailsService implements UserDetailsService {

    private final AgentRepository agentRepository;

    public AgentUserDetailsService(AgentRepository agentRepository) {
        this.agentRepository = agentRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // Matricule, e-mail ou numéro de téléphone, saisi sous n'importe quelle forme (cf. Identifiers).
        Agent agent = agentRepository.findByLogin(username)
                .orElseThrow(() -> new UsernameNotFoundException("Agent introuvable : " + username));

        return User.withUsername(agent.getUsername())
                .password(agent.getPasswordHash())
                .authorities(authorities(agent.getRole()).toArray(new String[0]))
                .disabled(!agent.isActive())
                .build();
    }

    // Un rôle = une autorité. Le SUPER_ADMIN ne reçoit pas ROLE_ADMIN : les règles d'accès le
    // nomment explicitement à côté de l'ADMIN, dont il a tous les droits (cf. SecurityConfig).
    private List<String> authorities(AgentRole role) {
        List<String> authorities = new ArrayList<>();
        authorities.add("ROLE_" + role.name());
        return authorities;
    }
}
