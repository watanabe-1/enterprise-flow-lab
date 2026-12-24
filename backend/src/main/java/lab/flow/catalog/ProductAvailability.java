package lab.flow.catalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductAvailability {

  private final ProductMapper products;

  ProductAvailability(ProductMapper products) {
    this.products = products;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean activeForRequest(String sku) {
    return Boolean.TRUE.equals(products.activeForRequest(sku));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean serialized(String sku) {
    return products.find(sku).serialized();
  }

  public boolean known(String sku) {
    return products.find(sku) != null;
  }
}
