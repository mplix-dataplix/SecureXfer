package com.example.my_drive.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HeaderWriterLogoutHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CsrfException;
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

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,@Value("${app.session.timeout-minutes}") long timeoutMinutes) throws Exception {

        http
            
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/login", 
                    "/register",
                     "/css/**", 
                     "/js/**", 
                     "/img/**",
                     "/error"
                     ).permitAll()
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .requestMatchers("/user/**").hasRole("USER")
                .anyRequest().authenticated())

            .formLogin(form -> form
                .loginPage("/login")
                .usernameParameter("username")
                .passwordParameter("password")
                .defaultSuccessUrl("/dashboard", true)
                .failureUrl("/login?error")
                .permitAll())

            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/login?logout")
                .deleteCookies("JSESSIONID")
                .addLogoutHandler(new HeaderWriterLogoutHandler(new ClearSiteDataHeaderWriter(
                        ClearSiteDataHeaderWriter.Directive.CACHE,
                        ClearSiteDataHeaderWriter.Directive.COOKIES ))))

            .requestCache(cache -> cache.requestCache(new NullRequestCache()))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(this::notSignedIn)
                .accessDeniedHandler(this::accessDenied))

            
            .headers(headers -> headers
                .contentSecurityPolicy(csp -> csp.policyDirectives(CSP))
                .frameOptions(frame -> frame.deny()))

            .addFilterBefore(new IdleTimeoutFilter(Duration.ofMinutes(timeoutMinutes)), SecurityContextHolderFilter.class);

        return http.build();
    }


    private void notSignedIn(HttpServletRequest request, HttpServletResponse response,AuthenticationException ex) throws IOException {
        boolean expired=request.getAttribute(IdleTimeoutFilter.IDLE_EXPIRED) != null;
        
            response.sendRedirect(request.getContextPath() + "/login" + (expired ? "?expired" : ""));
        
    }

  
    private void accessDenied(HttpServletRequest request, HttpServletResponse response,AccessDeniedException ex) throws IOException {
        if (!(ex instanceof CsrfException)) 
            {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
         
            String page= "/register".equals(request.getServletPath()) ? "/register" : "/login";
            response.sendRedirect(request.getContextPath() +page+ "?expired");
        }
    

    
}