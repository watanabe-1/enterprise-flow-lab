package lab.flow;

import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
class SessionController {

  @GetMapping("/health")
  Map<String, Boolean> health() {
    return Map.of("ready", true);
  }

  @GetMapping("/api/me")
  Map<String, Boolean> current(Authentication principal) {
    return Map.of(
      "admin",
      principal
        .getAuthorities()
        .stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_admin"))
    );
  }
}
