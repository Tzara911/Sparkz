// Sparkz Group
// This file turns invalid My Profile fields into a readable 400 message for the profile page.

package com.sparkz.sparkz.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Spring's default 400 says only "Invalid request content.", and profile.js shows the
 * response's "detail". This puts each field's message there instead, and also returns
 * them per field under "errors". Ordered first so it wins over the default handler.
 */
@RestControllerAdvice(assignableTypes = ProfileController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ProfileErrors {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail invalidFields(MethodArgumentNotValidException exception) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), message(error));
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
            errors.isEmpty() ? "Please check your profile details." : String.join(" ", errors.values()));
        problem.setProperty("errors", errors);
        return problem;
    }

    /** Our messages are full sentences; built-in ones ("must not be blank") get the field name in front. */
    private static String message(FieldError error) {
        String text = error.getDefaultMessage() == null ? "is invalid" : error.getDefaultMessage();
        if (!text.isEmpty() && Character.isUpperCase(text.charAt(0))) return text;
        return error.getField() + " " + text + ".";
    }
}
