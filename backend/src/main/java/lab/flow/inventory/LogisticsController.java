package lab.flow.inventory;

import java.util.Map;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/logistics")
class LogisticsController {

  private final LogisticsService service;

  LogisticsController(LogisticsService service) {
    this.service = service;
  }

  private String login(JwtAuthenticationToken user) {
    return user.getToken().getClaimAsString("preferred_username");
  }

  private boolean role(JwtAuthenticationToken user, String role) {
    return user
      .getAuthorities()
      .stream()
      .anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
  }

  @PostMapping
  LogisticsService.Result change(
    @RequestBody LogisticsService.Command cmd,
    JwtAuthenticationToken user
  ) {
    LogisticsService.valid(cmd.action() != null);
    String required = switch (cmd.action()) {
      case "ORDER" -> "purchasing";
      case "SALE", "RESERVE", "CANCEL" -> "sales";
      case "REJECT" -> "warehouse";
      case "PICK", "PACK", "SHIP", "RETURN", "RELEASE", "DEFECT" -> "warehouse";
      case "ADJUST" -> "warehouse";
      case "AUTHORIZE" -> "admin";
      case "RECEIVE", "ACCEPT", "STORE" -> "warehouse";
      default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    };
    LogisticsService.permitted(role(user, required));
    return service.execute(cmd, login(user));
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
