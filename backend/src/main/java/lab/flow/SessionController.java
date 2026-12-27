package lab.flow;

import java.util.Map;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
class SessionController {

  @GetMapping("/health")
  Map<String, Boolean> health() {
    return Map.of("ready", true);
  }

  @GetMapping("/api/me")
  Map<String, Object> current(JwtAuthenticationToken principal) {
    return Map.of(
      "login",
      principal.getToken().getClaimAsString("preferred_username"),
      "accounting",
      principal
        .getAuthorities()
        .stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_accounting")),
      "logistics",
      principal
        .getAuthorities()
        .stream()
        .anyMatch(a ->
          java.util.Set.of(
            "ROLE_purchasing",
            "ROLE_sales",
            "ROLE_admin",
            "ROLE_warehouse"
          ).contains(a.getAuthority())
        ),
      "warehouse",
      principal
        .getAuthorities()
        .stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_warehouse")),
      "purchasing",
      principal
        .getAuthorities()
        .stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_purchasing")),
      "admin",
      principal
        .getAuthorities()
        .stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_admin"))
    );
  }
}
