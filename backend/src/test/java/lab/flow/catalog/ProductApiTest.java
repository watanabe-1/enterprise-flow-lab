package lab.flow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProductApiTest {

  @Test
  @Transactional
  void rejectsEmptySkuSegment(@Autowired JdbcTemplate jdbc) {
    assertThatThrownBy(() ->
      jdbc.update(
        "INSERT INTO product (sku, name, serialized) VALUES (?, ?, ?)",
        "TEST--001",
        "入力検査",
        false
      )
    )
      .isInstanceOf(DataIntegrityViolationException.class)
      .hasMessageContaining("product_sku_segments");
  }

  @Test
  @Transactional
  void rejectsBlankName(@Autowired JdbcTemplate jdbc) {
    assertThatThrownBy(() ->
      jdbc.update(
        "INSERT INTO product (sku, name, serialized) VALUES (?, ?, ?)",
        "TEST-001",
        "   ",
        false
      )
    )
      .isInstanceOf(DataIntegrityViolationException.class)
      .hasMessageContaining("product_name_check");
  }

  @Test
  void readsAllProductsInSkuOrder(@LocalServerPort int port, @Autowired JdbcTemplate jdbc) {
    Product[] products = RestClient.create()
      .get()
      .uri("http://localhost:" + port + "/api/products")
      .header("Authorization", TestIdentity.bearer("warehouse"))
      .retrieve()
      .body(Product[].class);
    assertThat(products)
      .hasSize(jdbc.queryForObject("SELECT count(*) FROM product WHERE NOT retired", Integer.class))
      .allMatch(p -> !p.retired());
    assertThat(products).extracting(Product::sku).isSorted();
  }
}
