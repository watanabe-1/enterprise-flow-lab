package lab.flow.catalog;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
interface ProductMapper {
    @Select("SELECT sku, name, serialized FROM product ORDER BY sku")
    List<Product> findAll();
}
