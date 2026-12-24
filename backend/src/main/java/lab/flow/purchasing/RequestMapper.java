package lab.flow.purchasing;

import java.time.OffsetDateTime;
import org.apache.ibatis.annotations.*;

@Mapper
interface RequestMapper {
  record Event(
    String number,
    String sku,
    String actor,
    String organization,
    OffsetDateTime occurredAt,
    String previousState,
    String currentState
  ) {}

  @Select(
    """
    SELECT e.number,e.sku,e.actor,e.organization,e.occurred_at,e.previous_state,e.current_state
    FROM purchase_event e JOIN purchase_request r ON e.number=r.number
    WHERE e.number=#{number} AND (r.applicant=#{member.login} OR (#{member.approver} AND r.organization=#{member.organization}))
    ORDER BY e.id
    """
  )
  java.util.List<Event> history(@Param("number") String number, @Param("member") Member actor);

  record Member(String login, String organization, boolean approver) {}

  record Document(
    String number,
    String applicant,
    String organization,
    String sku,
    int quantity,
    String state,
    OffsetDateTime submittedAt
  ) {}

  @Select(
    "SELECT login,organization,can_approve FROM purchasing_member WHERE login=#{login} FOR SHARE"
  )
  Member member(String login);

  String COLUMNS = "number,applicant,organization,sku,quantity,state,submitted_at";

  @Select(
    "SELECT " +
      COLUMNS +
      " FROM purchase_request WHERE applicant=#{login} OR (#{approver} AND organization=#{organization}) ORDER BY submitted_at DESC, number"
  )
  java.util.List<Document> visible(Member actor);

  @Select("SELECT " + COLUMNS + " FROM purchase_request WHERE number=#{number} FOR UPDATE")
  Document lock(String number);

  @Update("UPDATE purchase_request SET state='APPROVED' WHERE number=#{number} AND state='PENDING'")
  int approve(String number);

  // A second lookup must see a commit made while waiting for the product row.
  @Options(flushCache = Options.FlushCachePolicy.TRUE)
  @Select(
    "SELECT " +
      COLUMNS +
      " FROM purchase_request WHERE applicant=#{login} AND request_key=CAST(#{key} AS uuid)"
  )
  Document existing(@Param("login") String login, @Param("key") String key);

  @Insert(
    """
    INSERT INTO purchase_request(applicant,organization,request_key,sku,quantity)
    VALUES(#{member.login},#{member.organization},CAST(#{input.requestKey} AS uuid),#{input.sku},#{input.quantity})
    ON CONFLICT (applicant,request_key) DO NOTHING
    """
  )
  int insert(@Param("member") Member member, @Param("input") Submission input);

  @Insert(
    """
    INSERT INTO purchase_event(number,sku,actor,organization,previous_state,current_state)
    VALUES(#{doc.number},#{doc.sku},#{member.login},#{member.organization},#{previous},#{doc.state})
    """
  )
  int append(
    @Param("doc") Document doc,
    @Param("member") Member member,
    @Param("previous") String previous
  );
}
