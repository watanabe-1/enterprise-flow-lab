package lab.flow.catalog;

class ProductConflict extends RuntimeException {

  final String field;
  final String code;

  ProductConflict(String field, String code) {
    this.field = field;
    this.code = code;
  }
}
