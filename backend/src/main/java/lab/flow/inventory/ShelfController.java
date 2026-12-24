package lab.flow.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.apache.ibatis.annotations.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/shelves")
class ShelfController {

  record Shelf(
    @NotNull @Pattern(regexp = "[A-Z0-9-]{1,32}") String warehouse,
    @NotNull @Pattern(regexp = "[A-Z0-9-]{1,32}") String bin
  ) {}

  private final ShelfMapper shelves;

  ShelfController(ShelfMapper shelves) {
    this.shelves = shelves;
  }

  @GetMapping
  List<Shelf> list() {
    return shelves.list();
  }

  @PostMapping
  Shelf create(@RequestBody @Valid Shelf shelf) {
    if (shelves.add(shelf) != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
    return shelf;
  }
}

@Mapper
interface ShelfMapper {
  @Select("SELECT warehouse,bin FROM shelf ORDER BY warehouse,bin")
  List<ShelfController.Shelf> list();

  @Insert(
    "INSERT INTO shelf SELECT code,#{bin} FROM warehouse WHERE code=#{warehouse} ON CONFLICT DO NOTHING"
  )
  int add(ShelfController.Shelf shelf);
}
