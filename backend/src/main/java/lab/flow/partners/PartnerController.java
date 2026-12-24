package lab.flow.partners;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/partners")
class PartnerController {

  private final PartnerDirectory directory;

  PartnerController(PartnerDirectory directory) {
    this.directory = directory;
  }

  @GetMapping
  List<PartnerDirectory.Entry> list(@RequestParam(required = false) String role) {
    return directory.find(role);
  }

  @PostMapping
  PartnerDirectory.Entry save(@Valid @RequestBody PartnerDirectory.Entry entry) {
    return directory.save(entry);
  }
}
