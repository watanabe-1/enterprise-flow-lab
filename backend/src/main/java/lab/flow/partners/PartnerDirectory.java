package lab.flow.partners;

import jakarta.validation.constraints.*;
import java.time.*;
import java.util.List;
import org.apache.ibatis.annotations.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PartnerDirectory {

  public record Entry(
    @NotNull @Pattern(regexp = "[A-Z0-9-]{1,32}") String id,
    @NotBlank @Size(max = 100) String name,
    @NotNull @Pattern(regexp = "SUPPLIER|CUSTOMER") String role,
    @NotNull LocalDate start,
    @NotNull LocalDate end,
    @NotNull Boolean stopped
  ) {}

  private final PartnerMapper partners;

  PartnerDirectory(PartnerMapper partners) {
    this.partners = partners;
  }

  @Transactional
  Entry save(Entry data) {
    if (data.start().isAfter(data.end())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    partners.register(data);
    if (!data.name().equals(partners.name(data.id()))) throw new ResponseStatusException(
      HttpStatus.CONFLICT
    );
    partners.setRole(data);
    return data;
  }

  List<Entry> find(String role) {
    return partners.list(role, LocalDate.now(ZoneId.of("Asia/Tokyo")));
  }

  @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
  public void requireActive(String id, String role, LocalDate date) {
    if (partners.active(id, role, date) == null) throw new ResponseStatusException(
      HttpStatus.CONFLICT
    );
  }
}

@Mapper
interface PartnerMapper {
  @Insert("INSERT INTO partner(id,name) VALUES (#{id},#{name}) ON CONFLICT DO NOTHING")
  int register(PartnerDirectory.Entry data);

  @Select("SELECT name FROM partner WHERE id=#{id} FOR SHARE")
  String name(String id);

  @Insert(
    """
    INSERT INTO partner_role(partner_id,role,valid_from,valid_to,stopped)
    VALUES(#{id},#{role},#{start},#{end},#{stopped})
    ON CONFLICT(partner_id,role) DO UPDATE SET valid_from=excluded.valid_from,valid_to=excluded.valid_to,stopped=excluded.stopped
    """
  )
  int setRole(PartnerDirectory.Entry data);

  @Select(
    """
    SELECT p.id,p.name,r.role,r.valid_from,r.valid_to,r.stopped
    FROM partner p JOIN partner_role r ON p.id=r.partner_id
    WHERE CAST(#{role} AS text) IS NULL OR (r.role=#{role} AND NOT stopped AND #{date} BETWEEN valid_from AND valid_to)
    ORDER BY p.id,r.role
    """
  )
  List<PartnerDirectory.Entry> list(@Param("role") String role, @Param("date") LocalDate date);

  @Select(
    """
    SELECT partner_id FROM partner_role WHERE partner_id=#{id} AND role=#{role}
    AND NOT stopped AND #{date} BETWEEN valid_from AND valid_to FOR SHARE
    """
  )
  String active(@Param("id") String id, @Param("role") String role, @Param("date") LocalDate date);
}
