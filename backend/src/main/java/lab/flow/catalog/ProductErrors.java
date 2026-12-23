package lab.flow.catalog;

import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes = ProductController.class)
class ProductErrors {

  record Error(String field, String code) {}

  @ExceptionHandler(ProductConflict.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  Error conflict(ProductConflict ex) {
    return new Error(ex.field, ex.code);
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Error invalid(MethodArgumentNotValidException ex) {
    var field = ex.getBindingResult().getFieldError();
    return new Error(field == null ? "body" : field.getField(), "invalid");
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Error malformed() {
    return new Error("body", "invalid");
  }
}
