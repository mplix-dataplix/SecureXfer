package com.example.my_drive.config;

import com.example.my_drive.model.Permission;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HeaderWriterLogoutHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.header.writers.ClearSiteDataHeaderWriter;
import org.springframework.security.web.savedrequest.NullRequestCache;

import java.io.IOException;
import java.time.Duration;

@Configuration
public class SecurityConfig {

    private static final String CSP= "default-src 'none'; connect-src 'self';script-src 'self'; style-src 'self'; img-src 'self' data:; form-action 'self'; frame-ancestors 'none'; base-uri 'none'";

    @Bean
    public PasswordEncoder passwordEncoder()
     {
        return new BCryptPasswordEncoder(12);
    }

    /** Knows every signed-in session, so an admin can sign someone out (lock, edit, delete). */
    @Bean
    public SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    /** Tells the registry when a session ends. */
    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,SessionRegistry sessionRegistry,@Value("${app.session.timeout-minutes}") long timeoutMinutes) throws Exception {

        http
            
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/login", "/css/**", "/js/**", "/img/**", "/error").permitAll()

                // Every page is /{area}/{feature}. The area (see Area) only starts the address, so one * stands for it
                // and the feature decides who may enter. The most specific rule comes first.
                .requestMatchers("/*/accounts/reset-password/**").hasAuthority(Permission.RESET_PASSWORDS.name())
                .requestMatchers("/*/accounts/**").hasAuthority(Permission.MANAGE_USERS.name())
                .requestMatchers("/*/uploads/**").hasAuthority(Permission.VIEW_UPLOAD_HISTORY.name())
                .requestMatchers("/*/share-reports/**").hasAuthority(Permission.VIEW_SHARE_REPORTS.name())
                .requestMatchers("/*/roles/**").hasAuthority(Permission.MANAGE_ROLES.name())
                .requestMatchers("/*/network/**").hasAuthority(Permission.MANAGE_NETWORK.name())
                .requestMatchers("/*/ntp/**").hasAuthority(Permission.MANAGE_TIME.name())
                .requestMatchers("/*/syslog/**").hasAuthority(Permission.MANAGE_SYSLOG.name())
                .requestMatchers("/*/dashboard/widgets/**").hasAuthority(Permission.VIEW_DASHBOARD_WIDGETS.name())

                .requestMatchers("/*/dashboard/layout/**").hasAuthority(Permission.EDIT_DASHBOARD.name())

                // The features everyone who is signed in has ("/dashboard" only sends them on to their own area).
                .requestMatchers("/dashboard", "/*/dashboard", "/*/drive/**", "/*/profile/**").authenticated()

                // A new feature gets its own line above. Until it does, it stays closed.
                .anyRequest().denyAll())

            .formLogin(form -> form
                .loginPage("/login")
                .usernameParameter("username")
                .passwordParameter("password")
                .defaultSuccessUrl("/dashboard", true)
                .failureHandler(this::loginFailed)
                .permitAll())

            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/login?logout")
                .deleteCookies("JSESSIONID")
                .addLogoutHandler(new HeaderWriterLogoutHandler(new ClearSiteDataHeaderWriter(
                        ClearSiteDataHeaderWriter.Directive.CACHE,
                        ClearSiteDataHeaderWriter.Directive.COOKIES ))))

            // maximumSessions(-1) = unlimited sessions per person; it is only here to fill the registry.
            .sessionManagement(session -> session
                .maximumSessions(-1)
                .sessionRegistry(sessionRegistry)
                .expiredUrl("/login?ended"))

            .requestCache(cache -> cache.requestCache(new NullRequestCache()))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(this::notSignedIn)
                .accessDeniedHandler(this::accessDenied))

            
            .headers(headers -> headers
                .contentSecurityPolicy(csp -> csp.policyDirectives(CSP))
                .frameOptions(frame -> frame.deny()))

            .addFilterBefore(new IdleTimeoutFilter(Duration.ofMinutes(timeoutMinutes)), SecurityContextHolderFilter.class)
            .addFilterAfter(registerMissingSession(sessionRegistry), AnonymousAuthenticationFilter.class);

        return http.build();
    }


    /** A restart empties the registry while browsers stay signed in, so put those sessions back. */
    private OncePerRequestFilter registerMissingSession(SessionRegistry registry) {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                HttpSession session = request.getSession(false);
                if (session != null && auth != null && auth.isAuthenticated()
                        && !(auth instanceof AnonymousAuthenticationToken)
                        && registry.getSessionInformation(session.getId()) == null) {
                    registry.registerNewSession(session.getId(), auth.getPrincipal());
                }
                chain.doFilter(request, response);
            }
        };
    }

    private void loginFailed(HttpServletRequest request, HttpServletResponse response,AuthenticationException ex) throws IOException {
        String reason = ex instanceof LockedException ? "accountLocked"
        : ex instanceof DisabledException ? "httpDisabled"
        : "error";
        response.sendRedirect(request.getContextPath() + "/login?" + reason);
    }

    private void notSignedIn(HttpServletRequest request, HttpServletResponse response,AuthenticationException ex) throws IOException {
        boolean expired=request.getAttribute(IdleTimeoutFilter.IDLE_EXPIRED) != null;
        
            response.sendRedirect(request.getContextPath() + "/login" + (expired ? "?expired" : ""));
        
    }

  
private void accessDenied(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex) throws IOException {
    if (!(ex instanceof CsrfException)) {
        response.sendError(HttpServletResponse.SC_FORBIDDEN);
        return;
    }
    response.sendRedirect(request.getContextPath() + "/login?expired");
}
    
}