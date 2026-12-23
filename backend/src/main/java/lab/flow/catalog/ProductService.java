package lab.flow.catalog;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProductService {

  private final ProductMapper products;

  ProductService(ProductMapper products) {
    this.products = products;
  }

  @Transactional
  public Product create(CreateProduct input) {
    var product = new Product(input.sku(), input.name(), input.serialized(), 0, false);
    if (products.insert(product) != 1) throw new ProductConflict("sku", "duplicate");
    return product;
  }
}
