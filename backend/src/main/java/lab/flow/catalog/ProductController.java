package lab.flow.catalog;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ProductController {
    private final ProductMapper products;

    ProductController(ProductMapper products) {
        this.products = products;
    }

    @GetMapping("/api/products")
    List<Product> list() {
        return products.findAll();
    }
}
