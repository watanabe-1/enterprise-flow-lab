package lab.flow.purchasing;

import lab.flow.catalog.ProductAvailability;
import lab.flow.purchasing.RequestMapper.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class RequestService {

  private final RequestMapper requests;
  private final ProductAvailability products;

  RequestService(RequestMapper requests, ProductAvailability products) {
    this.requests = requests;
    this.products = products;
  }

  Member member(String login) {
    var member = requests.member(login);
    if (member == null) throw new Problem(HttpStatus.FORBIDDEN, "actor", "forbidden");
    return member;
  }

  record Result(Document document, boolean created) {}

  @Transactional
  public Result submit(String login, Submission input) {
    var user = member(login);
    var previous = requests.existing(login, input.requestKey());
    if (previous != null) return replay(previous, input);
    if (!products.activeForRequest(input.sku())) {
      // A concurrent submission may have committed just before retirement.
      var committed = requests.existing(login, input.requestKey());
      if (committed != null) return replay(committed, input);
      throw unavailable();
    }
    int count = requests.insert(user, input);
    var saved = requests.existing(login, input.requestKey());
    if (count == 0) return replay(saved, input);
    log(saved, user, null);
    return new Result(saved, true);
  }

  private Result replay(Document doc, Submission input) {
    if (!doc.sku().equals(input.sku()) || doc.quantity() != input.quantity()) throw new Problem(
      HttpStatus.CONFLICT,
      "requestKey",
      "different_content"
    );
    return new Result(doc, false);
  }

  private Problem unavailable() {
    return new Problem(HttpStatus.CONFLICT, "sku", "unavailable");
  }

  private void log(Document doc, Member actor, String previous) {
    if (requests.append(doc, actor, previous) != 1) throw new IllegalStateException(
      "Missing request history"
    );
  }
}
