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
}
