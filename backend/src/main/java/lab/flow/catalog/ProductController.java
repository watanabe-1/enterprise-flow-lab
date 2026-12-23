package lab.flow.catalog;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
class ProductController {

  private final ProductMapper products;

  private final ProductService service;

  ProductController(ProductMapper products, ProductService service) {
    this.products = products;
    this.service = service;
  }

  @GetMapping("/api/products")
  List<Product> list(@RequestParam(defaultValue = "false") boolean includeRetired) {
    return products.findAll(includeRetired);
  }

  @PostMapping("/api/products")
  @ResponseStatus(HttpStatus.CREATED)
  Product create(@Valid @RequestBody CreateProduct input) {
    return service.create(input);
  }
}
