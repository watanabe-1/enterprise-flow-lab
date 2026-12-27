package lab.flow;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class CatalogSecurity {

  @Bean
  SecurityFilterChain api(HttpSecurity http) throws Exception {
    var roles = new JwtGrantedAuthoritiesConverter();
    roles.setAuthoritiesClaimName("catalog_roles");
    roles.setAuthorityPrefix("ROLE_");
    var converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(roles);
    return http
      .securityMatcher("/**")
      .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
      .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"))
      .authorizeHttpRequests(auth ->
        auth
          .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR)
          .permitAll()
          .requestMatchers("/health")
          .permitAll()
          .requestMatchers(HttpMethod.GET, "/api/planning")
          .hasAnyRole("purchasing", "admin", "accounting")
          .requestMatchers("/api/closing", "/api/closing/**")
          .hasAnyRole("accounting", "admin")
          .requestMatchers("/api/production")
          .hasAnyRole("purchasing", "warehouse", "accounting", "admin")
          .requestMatchers("/api/assets")
          .hasAnyRole("warehouse", "accounting")
          .requestMatchers("/api/budgets", "/api/consolidation")
          .hasRole("accounting")
          .requestMatchers("/api/delivery-dates")
          .hasRole("warehouse")
          .requestMatchers(HttpMethod.GET, "/api/calendar")
          .hasAnyRole("warehouse", "purchasing", "sales", "admin", "accounting")
          .requestMatchers("/api/accounting", "/api/accounting/bills", "/api/accounting/annual")
          .hasRole("accounting")
          .requestMatchers("/api/logistics", "/api/logistics/counts")
          .hasAnyRole("purchasing", "warehouse", "sales", "admin")
          .requestMatchers("/api/purchase-requests", "/api/purchase-requests/**")
          .hasRole("purchasing")
          .requestMatchers(
            HttpMethod.GET,
            "/api/products",
            "/api/me",
            "/api/partners",
            "/api/shelves"
          )
          .hasAnyRole("purchasing", "warehouse", "sales", "accounting", "admin")
          .requestMatchers("/api/products", "/api/products/**", "/api/partners", "/api/shelves")
          .hasRole("admin")
          .anyRequest()
          .denyAll()
      )
      .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
      .build();
  }
}
