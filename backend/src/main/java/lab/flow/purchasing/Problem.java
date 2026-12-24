package lab.flow.purchasing;

import org.springframework.http.HttpStatus;

class Problem extends RuntimeException {

  final HttpStatus status;
  final String field;
  final String code;

  Problem(HttpStatus status, String field, String code) {
    this.status = status;
    this.field = field;
    this.code = code;
  }
}
