package lab.flow.purchasing;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/purchase-requests")
class RequestController {

  private final RequestService service;

  RequestController(RequestService service) {
    this.service = service;
  }

  private String login(JwtAuthenticationToken user) {
    return user.getToken().getClaimAsString("preferred_username");
  }

  @GetMapping
  RequestService.Inbox list(JwtAuthenticationToken user) {
    return service.list(login(user));
  }

  @GetMapping("/{number}/history")
  java.util.List<RequestMapper.Event> history(
    JwtAuthenticationToken user,
    @PathVariable String number
  ) {
    return service.history(login(user), number);
  }

  @PostMapping("/{number}/approve")
  RequestMapper.Document approve(JwtAuthenticationToken user, @PathVariable String number) {
    return service.approve(login(user), number);
  }

  @PostMapping
  ResponseEntity<RequestMapper.Document> submit(
    JwtAuthenticationToken user,
    @RequestBody @Valid Submission input
  ) {
    var result = service.submit(login(user), input);
    return ResponseEntity.status(result.created() ? 201 : 200).body(result.document());
  }

  @ExceptionHandler(Problem.class)
  ResponseEntity<?> problem(Problem problem) {
    return ResponseEntity.status(problem.status).body(
      Map.of("field", problem.field, "code", problem.code)
    );
  }

  @ExceptionHandler(org.springframework.dao.DataAccessException.class)
  ResponseEntity<?> storageFailure(org.springframework.dao.DataAccessException error) {
    org.slf4j.LoggerFactory.getLogger(RequestController.class).error(
      "Purchase request persistence failed ({})",
      error.getClass().getSimpleName()
    );
    return ResponseEntity.internalServerError().body(
      Map.of("field", "request", "code", "storage_failure")
    );
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    HttpMessageNotReadableException.class,
  })
  ResponseEntity<?> invalid(Exception ex) {
    String field = "body";
    if (
      ex instanceof MethodArgumentNotValidException invalid &&
      invalid.getBindingResult().getFieldError() != null
    ) field = invalid.getBindingResult().getFieldError().getField();
    return ResponseEntity.badRequest().body(Map.of("field", field, "code", "invalid"));
  }
}
