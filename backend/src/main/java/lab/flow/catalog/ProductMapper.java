package lab.flow.catalog;

import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
interface ProductMapper {
  @Select(
    "SELECT sku, name, serialized, version, retired FROM product WHERE #{includeRetired} OR NOT retired ORDER BY sku"
  )
  List<Product> findAll(boolean includeRetired);

  @Insert(
    "INSERT INTO product (sku,name,serialized) VALUES (#{sku},#{name},#{serialized}) ON CONFLICT (sku) DO NOTHING"
  )
  int insert(Product product);
}
