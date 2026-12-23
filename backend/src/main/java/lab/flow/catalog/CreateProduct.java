package lab.flow.catalog;

import jakarta.validation.constraints.*;

record CreateProduct(
  @NotNull @Size(min = 1, max = 32) @Pattern(regexp = "[A-Z0-9]+(-[A-Z0-9]+)*") String sku,
  @NotBlank @Size(max = 100) String name,
  @NotNull Boolean serialized
) {}
