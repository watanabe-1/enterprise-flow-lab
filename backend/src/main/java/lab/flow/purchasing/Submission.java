package lab.flow.purchasing;

import jakarta.validation.constraints.*;

record Submission(
  @NotNull
  @Pattern(regexp = "[A-Fa-f0-9]{8}(-[A-Fa-f0-9]{4}){3}-[A-Fa-f0-9]{12}")
  String requestKey,
  @NotNull @Size(max = 32) @Pattern(regexp = "[A-Z0-9]+(-[A-Z0-9]+)*") String sku,
  @NotNull @Positive Integer quantity
) {}
