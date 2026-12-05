package com.sparkz.sparkz.matching;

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
    UserDetailsService demoUsers(@Value("${sparkz.local.password:local-demo}") String password) {
        return new InMemoryUserDetailsManager(
            User.withUsername("00000000-0000-0000-0000-000000000001").password("{noop}" + password).roles("USER").build(),
            User.withUsername("00000000-0000-0000-0000-000000000002").password("{noop}" + password).roles("USER").build());
    }

    @Bean
    SecurityFilterChain localSecurity(HttpSecurity http,
            @Value("${sparkz.auth.issuer:}") String configuredIssuer,
            @Value("${SUPABASE_URL:}") String supabaseUrl,
            @Value("${sparkz.auth.audience:authenticated}") String audience) throws Exception {
        String issuer = resolveIssuer(configuredIssuer, supabaseUrl);
        http.authorizeHttpRequests(a -> a.requestMatchers("/", "/index.html", "/sparkz-layout.css",
                    "/login.html", "/login.css", "/google-login.js", "/sparkz-auth.js", "/api/config",
                    "/availability.html", "/availability.js", "/availability.css",
                    "/matches.html", "/matches.js", "/matches.css", "/browse.html", "/discovery.js", "/discovery.css",
                    "/sessions.html", "/sessions.js", "/sessions.css", "/profile.html", "/profile.js", "/profile.css",
                    "/sparkz-auth.js", "/onboarding.html", "/onboarding.js",
                    "/mailbox.html", "/mailbox.js", "/mailbox.css",
                    "/blocked-users.html", "/blocked-users.js",
                    "/sparkz-theme.css", "/sparkz-shell.js", "/fonts/**", "/images/**").permitAll()
                .anyRequest().authenticated())
            .httpBasic(Customizer.withDefaults());

        http.csrf(csrf -> {
            csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse());
            if (!issuer.isBlank()) {
                // Bearer requests are not vulnerable to browser CSRF; keep CSRF checks for demo Basic auth.
                csrf.ignoringRequestMatchers(request -> {
                    String authorization = request.getHeader("Authorization");
                    return authorization != null && authorization.startsWith("Bearer ");
                });
            }
        });
        if (!issuer.isBlank()) {
            http.oauth2ResourceServer(oauth -> oauth.jwt(jwt ->
                jwt.decoder(MatchSecurity.decoder(issuer, audience))));
        }
        return http.build();
    }

    static String resolveIssuer(String configuredIssuer, String supabaseUrl) {
        String issuer = configuredIssuer == null ? "" : configuredIssuer.trim();
        if (issuer.isBlank()) {
            issuer = supabaseUrl == null ? "" : supabaseUrl.trim();
            if (!issuer.isBlank() && !issuer.replaceAll("/+$", "").endsWith("/auth/v1"))
                issuer = issuer.replaceAll("/+$", "") + "/auth/v1";
        }
        return issuer.replaceAll("/+$", "");
    }
}

