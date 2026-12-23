package lab.flow.catalog;

public record Product(String sku, String name, boolean serialized, long version, boolean retired) {}
