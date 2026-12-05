package com.sparkz.sparkz.matching;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

@Configuration
@Profile({"local", "test"})
public class LocalMatchSecurity {
    @Bean
    UserDetailsService demoUsers(@Value("${sparkz.local.password:local-demo}") String password,
            @Value("${sparkz.local.demo-users:00000000-0000-0000-0000-000000000001,00000000-0000-0000-0000-000000000002}")
            List<UUID> userIds, @Value("${sparkz.local.demo-aliases:false}") boolean demoAliases) {
        var accounts = userIds.stream()
            .map(id -> User.withUsername(id.toString()).password("{noop}" + password).roles("USER").build())
            .toList();
        var users = new InMemoryUserDetailsManager(accounts);
        if (!demoAliases) return users;
        var aliases = Map.of(
            "avery.both", "00000000-0000-0000-0000-000000000001",
            "uma.teacher", "00000000-0000-0000-0000-000000000002",
            "mira.student", "00000000-0000-0000-0000-000000000003");
        return login -> users.loadUserByUsername(aliases.getOrDefault(login.toLowerCase(Locale.ROOT), login));
    }

    @Bean
    SecurityFilterChain localSecurity(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(a -> a.requestMatchers("/", "/index.html", "/sparkz-layout.css", "/popular-skills.js",
                    "/login.html", "/login.css", "/google-login.js", "/sparkz-auth.js", "/api/config",
                    "/availability.html", "/availability.js", "/availability.css",
                    "/matches.html", "/matches.js", "/matches.css", "/browse.html", "/discovery.js", "/discovery.css",
                    "/sessions.html", "/sessions.js", "/sessions.css", "/profile.html", "/profile.js", "/profile.css",
                    "/sparkz-auth.js", "/onboarding.html", "/onboarding.js",
                    "/mailbox.html", "/mailbox.js", "/mailbox.css",
                    "/blocked-users.html", "/blocked-users.js",
                    "/sparkz-theme.css", "/sparkz-shell.js", "/fonts/**", "/images/**").permitAll()
                .anyRequest().authenticated())
            .httpBasic(Customizer.withDefaults())
            .csrf(csrf -> csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()))
            .build();
    }
}

