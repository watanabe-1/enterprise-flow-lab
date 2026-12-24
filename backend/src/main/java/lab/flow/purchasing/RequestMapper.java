package lab.flow.purchasing;

import java.time.OffsetDateTime;
import org.apache.ibatis.annotations.*;

@Mapper
interface RequestMapper {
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
