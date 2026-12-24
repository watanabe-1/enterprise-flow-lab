package lab.flow.inventory;

import static lab.flow.inventory.LogisticsService.*;

import java.util.Map;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
class CountController {

  private final StockCounts counts;

  CountController(StockCounts counts) {
    this.counts = counts;
  }

  @PostMapping("/api/logistics/counts")
  Result submit(@RequestBody StockCounts.Command input, JwtAuthenticationToken user) {
    valid(input.action() != null && input.key() != null);
    String role = switch (input.action()) {
      case "REASSIGN" -> "sales";
      case "CYCLE", "SPOT", "COUNT", "RECOUNT" -> "warehouse";
      case "APPROVE" -> "admin";
      case "RESOLVE" -> "warehouse";
      case "SHORTAGE" -> "warehouse";
      default -> throw new org.springframework.web.server.ResponseStatusException(
        HttpStatus.BAD_REQUEST
      );
    };
    permitted(
      user
        .getAuthorities()
        .stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_" + role))
    );
    return counts.execute(input, user.getToken().getClaimAsString("preferred_username"));
  }

  @ExceptionHandler(DuplicateKeyException.class)
  ResponseEntity<?> duplicate() {
    return ResponseEntity.status(409).body(Map.of("code", "duplicate"));
  }

  @ExceptionHandler(DataAccessException.class)
  ResponseEntity<?> failure() {
    return ResponseEntity.internalServerError().body(Map.of("code", "storage_failure"));
  }
}
