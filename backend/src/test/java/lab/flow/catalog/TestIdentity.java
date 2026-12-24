package lab.flow.catalog;

import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

public class TestIdentity {

  public static String bearer(String role) {
    var form = new LinkedMultiValueMap<String, String>();
    form.add("grant_type", "client_credentials");
    form.add("client_id", "verify-" + role);
    form.add("client_secret", System.getenv("VERIFY_" + role.toUpperCase(java.util.Locale.ROOT)));
    var response = RestClient.create()
      .post()
      .uri(System.getenv("KEYCLOAK_INTERNAL") + "/realms/flow/protocol/openid-connect/token")
      .contentType(MediaType.APPLICATION_FORM_URLENCODED)
      .body(form)
      .retrieve()
      .body(Map.class);
    if (response == null || !response.containsKey("access_token")) throw new IllegalStateException(
      "Missing test token"
    );
    return "Bearer " + response.get("access_token");
  }
}
