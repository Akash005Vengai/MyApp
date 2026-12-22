package com.lifeos.bootstrap;

import com.lifeos.identity.application.IdentityDirectory;
import jakarta.servlet.DispatcherType;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class SecurityConfiguration {
    @Bean
    SecurityFilterChain applicationSecurity(HttpSecurity http, IdentityDirectory directory) throws Exception {
        return http
                .requestCache(cache -> cache.disable())
                .addFilterAfter(new SessionVersionFilter(directory), SecurityContextHolderFilter.class)
                .addFilterBefore(new IdentityRateLimitFilter(), UsernamePasswordAuthenticationFilter.class)
                .formLogin(login -> login
                        .loginPage("/api/v1/auth/login")
                        .loginProcessingUrl("/api/v1/auth/login")
                        .usernameParameter("email")
                        .successHandler((request, response, authentication) -> response.setStatus(204))
                        .failureHandler((request, response, exception) -> response.setStatus(401)))
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .deleteCookies("LIFEOS_SESSION")
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) -> response.setStatus(401)))
                .authorizeHttpRequests(authorize -> authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/api/v1/status", "/api/v1/auth/csrf")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/invitations/redeem", "/api/v1/auth/password/reset")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/me", "/api/v1/me/sessions",
                                "/api/v1/workspaces", "/api/v1/workspaces/{id}",
                                "/api/v1/workspaces/{id}/members", "/api/v1/workspaces/{id}/member-roles").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/workspaces").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/workspaces/{id}/members/{userId}").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/workspaces/{id}/members/{userId}").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/me/sessions", "/api/v1/me/sessions/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/admin/invitations", "/api/v1/admin/password-resets").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/users").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/admin/users/{id}/status").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/admin/users/{id}/global-roles/{role}").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/admin/users/{id}/global-roles/{role}").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/roles").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/admin/roles").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/admin/roles/{id}").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/admin/roles/{id}").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/modules/{key}/draft", "/api/v1/admin/modules/{key}/releases",
                                "/api/v1/admin/modules/{key}/draft/comparison", "/api/v1/admin/modules/{key}/configuration",
                                "/api/v1/workspaces/{workspaceId}/modules",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records/{id}",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records/{id}/relationships/{relationship}").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/admin/modules/{key}/draft",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records/{id}",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records/{id}/relationships/{relationship}",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records/{id}/relationships/{relationship}/{target}").authenticated()
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records/{id}/relationships/{relationship}/{target}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/admin/modules/{key}/releases",
                                "/api/v1/admin/modules/{key}/configuration/import-preview",
                                "/api/v1/admin/modules/{key}/releases/{id}/review",
                                "/api/v1/admin/modules/{key}/releases/{id}/apply", "/api/v1/admin/module-release-batches",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records/{id}/archive",
                                "/api/v1/workspaces/{workspaceId}/modules/{key}/records/{id}/restore").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/feedback", "/api/v1/admin/feedback").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/finance/ledger").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/finance/accounts", "/api/v1/finance/transactions").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/feedback").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/admin/feedback/{id}/status").authenticated()
                        .anyRequest().denyAll())
                .build();
    }
}
