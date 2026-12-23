package lab.flow.catalog;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
class ProductService {

  private final ProductMapper products;
  private final JsonMapper json;

  ProductService(ProductMapper products, JsonMapper json) {
    this.products = products;
    this.json = json;
  }

  @Transactional
  public Product create(CreateProduct input, String actor) {
    var product = new Product(input.sku(), input.name(), input.serialized(), 0, false);
    if (products.insert(product) != 1) throw new ProductConflict("sku", "duplicate");
    return record(actor, "CREATE", null, product);
  }

  @Transactional
  public Product rename(String sku, String name, long version, String actor) {
    return change(sku, name, false, version, actor);
  }

  @Transactional
  public Product retire(String sku, long version, String actor) {
    return change(sku, null, true, version, actor);
  }

  private Product change(String sku, String name, boolean retire, long version, String actor) {
    var before = products.find(sku);
    if (before == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    if (before.retired()) throw new ProductConflict("retired", "retired");
    if (before.version() != version) throw new ProductConflict("version", "stale");
    var after = new Product(
      sku,
      retire ? before.name() : name,
      before.serialized(),
      version + 1,
      retire
    );
    if (products.change(after) != 1) throw new ProductConflict("version", "stale");
    return record(actor, retire ? "RETIRE" : "RENAME", before, after);
  }

  private Product record(String actor, String operation, Product before, Product after) {
    if (
      products.audit(
        after.sku(),
        actor,
        operation,
        before == null ? null : json.writeValueAsString(before),
        json.writeValueAsString(after)
      ) != 1
    ) throw new IllegalStateException("Audit write failed");
    return after;
  }
}
