package web.feedback;

import application.FeedbackTicketService.Failure;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import web.dto.ApiErrorResponse;

/** Maps feedback refusals and unreadable bodies to the fixed error shapes of the feedback routes only. */
@RestControllerAdvice(assignableTypes = {FeedbackApiController.class, OwnerFeedbackApiController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FeedbackApiExceptionHandler {

    /** The 429 body; {@code ApiErrorResponse} has no retry field. */
    public record RateLimitedResponse(String error, String message, long retryAfterSeconds) {}

    @ExceptionHandler(Failure.class)
    public ResponseEntity<?> failure(Failure failure) {
        return switch (failure.code()) {
            case NOT_FOUND -> error(HttpStatus.NOT_FOUND, "TICKET_NOT_FOUND", failure.getMessage());
            case INVALID_REQUEST -> error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", failure.getMessage());
            case TICKET_CLOSED -> error(HttpStatus.CONFLICT, "TICKET_CLOSED", failure.getMessage());
            case TOO_MANY_OPEN_TICKETS -> error(HttpStatus.CONFLICT, "TOO_MANY_OPEN_TICKETS", failure.getMessage());
            case UNAVAILABLE -> error(HttpStatus.SERVICE_UNAVAILABLE, "DATA_STORE_UNAVAILABLE", failure.getMessage());
            case RATE_LIMITED -> ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(failure.retryAfterSeconds()))
                    .body(new RateLimitedResponse("FEEDBACK_RATE_LIMITED", failure.getMessage(),
                            failure.retryAfterSeconds()));
        };
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<?> unreadable() {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "The request body is not valid");
    }

    private static ResponseEntity<?> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new ApiErrorResponse(code, message));
    }
}
