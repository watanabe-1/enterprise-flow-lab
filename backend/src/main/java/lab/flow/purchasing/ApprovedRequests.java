package lab.flow.purchasing;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ApprovedRequests {

  private final RequestMapper requests;

  ApprovedRequests(RequestMapper requests) {
    this.requests = requests;
  }

  public record Line(String sku, int quantity) {}

  @Transactional(propagation = Propagation.MANDATORY)
  public Line requireOwn(String login, String number) {
    var member = requests.member(login);
    var doc = requests.lock(number);
    if (
      member == null || doc == null || !doc.applicant().equals(login)
    ) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    if (!doc.state().equals("APPROVED")) throw new ResponseStatusException(HttpStatus.CONFLICT);
    return new Line(doc.sku(), doc.quantity());
  }
}
