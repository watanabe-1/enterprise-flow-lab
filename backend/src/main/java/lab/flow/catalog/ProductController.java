package lab.flow.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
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
  Product create(@Valid @RequestBody CreateProduct input, JwtAuthenticationToken user) {
    return service.create(input, actor(user));
  }

  record Rename(@NotBlank @Size(max = 100) String name, @NotNull @PositiveOrZero Long version) {}

  record Retire(@NotNull @PositiveOrZero Long version) {}

  @PatchMapping("/api/products/{sku}")
  Product rename(
    @PathVariable String sku,
    @Valid @RequestBody Rename input,
    JwtAuthenticationToken user
  ) {
    return service.rename(sku, input.name(), input.version(), actor(user));
  }

  @PostMapping("/api/products/{sku}/retire")
  Product retire(
    @PathVariable String sku,
    @Valid @RequestBody Retire input,
    JwtAuthenticationToken user
  ) {
    return service.retire(sku, input.version(), actor(user));
  }

  private String actor(JwtAuthenticationToken user) {
    return user.getToken().getClaimAsString("preferred_username") + " (" + user.getName() + ")";
  }
}
