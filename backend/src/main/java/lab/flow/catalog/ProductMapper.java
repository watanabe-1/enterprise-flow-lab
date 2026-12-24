package lab.flow.catalog;

import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface ProductMapper {
  @Select("SELECT NOT retired FROM product WHERE sku=#{sku} FOR SHARE")
  Boolean activeForRequest(String sku);

  @Select(
    "SELECT sku, name, serialized, version, retired FROM product WHERE #{includeRetired} OR NOT retired ORDER BY sku"
  )
  List<Product> findAll(boolean includeRetired);

  @Insert(
    "INSERT INTO product (sku,name,serialized) VALUES (#{sku},#{name},#{serialized}) ON CONFLICT (sku) DO NOTHING"
  )
  int insert(Product product);

  @Select("SELECT sku,name,serialized,version,retired FROM product WHERE sku=#{sku}")
  Product find(String sku);

  @Update(
    "UPDATE product SET name=#{name},retired=#{retired},version=version+1 WHERE sku=#{sku} AND version=#{version}-1 AND NOT retired"
  )
  int change(Product next);

  @Insert(
    """
    INSERT INTO product_audit(sku, actor, operation, before_data, after_data)
    VALUES(#{sku}, #{actor}, #{operation}, CAST(#{before} AS jsonb), CAST(#{after} AS jsonb))
    """
  )
  int audit(
    @Param("sku") String sku,
    @Param("actor") String actor,
    @Param("operation") String operation,
    @Param("before") String before,
    @Param("after") String after
  );
}
