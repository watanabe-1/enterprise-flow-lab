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

  record Inbox(Member member, java.util.List<Document> requests) {}

  @Transactional
  public java.util.List<Event> history(String login, String number) {
    var items = requests.history(number, member(login));
    if (items.isEmpty()) throw new Problem(HttpStatus.NOT_FOUND, "number", "not_found");
    return items;
  }

  @Transactional
  public Inbox list(String login) {
    var actor = member(login);
    return new Inbox(actor, requests.visible(actor));
  }

  @Transactional
  public Document approve(String login, String number) {
    var actor = member(login);
    if (!actor.approver()) throw forbidden();
    var doc = requests.lock(number);
    if (
      doc == null ||
      !actor.organization().equals(doc.organization()) ||
      doc.applicant().equals(login)
    ) throw forbidden();
    if (!"PENDING".equals(doc.state())) throw new Problem(
      HttpStatus.CONFLICT,
      "state",
      "not_pending"
    );
    if (!products.activeForRequest(doc.sku())) throw unavailable();
    if (requests.approve(number) != 1) throw new Problem(
      HttpStatus.CONFLICT,
      "state",
      "not_pending"
    );
    var approved = requests.lock(number);
    log(approved, actor, doc.state());
    return approved;
  }

  private Problem forbidden() {
    return new Problem(HttpStatus.FORBIDDEN, "actor", "forbidden");
  }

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
