package jc121f1.services.auth.exceptions;

import jc121f1.common.validation.FieldViolation;
import jc121f1.common.validation.RequestValidationException;

import java.util.List;

/** A safe Auth request failure whose fixed message is returned to the caller. */
public class AuthValidationException extends RequestValidationException {
    private final String message;

    public AuthValidationException(String message) {
        this(message, List.of(new FieldViolation("request", "invalid")));
    }

    public AuthValidationException(String message, List<FieldViolation> violations) {
        super(violations);
        this.message = message;
    }

    @Override
    public String getMessage() {
        return message;
    }
}
