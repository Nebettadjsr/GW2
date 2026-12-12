package web.feedback;

import application.FeedbackTicketService;
import application.FeedbackTicketService.Failure;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import web.access.AccountAccessHttp;
import web.access.RequestAccountContext;
import web.dto.ApiErrorResponse;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/**
 * The player's own feedback tickets. {@code AccountAccessInterceptor} guards every route here; the account
 * comes only from the context it resolved, so a ticket of another account is simply "not found".
 */
@RestController
@RequestMapping("/api/account/feedback")
public class FeedbackApiController {

    /** The author is never a request field: only these fields are read, others are ignored. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CreateRequest(FeedbackTicketService.Kind kind, String title, String text, Boolean replyInGame,
                                Boolean consent, String clientInfo) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageRequest(String text) {}

    private final FeedbackTicketService service;
    private final AccountAccessHttp http;

    public FeedbackApiController(FeedbackTicketService service, AccountAccessHttp http) {
        this.service = service;
        this.http = http;
    }

    @GetMapping("/tickets")
    public ResponseEntity<?> list(HttpServletRequest request) {
        var tickets = service.list(accountOf(request)).stream().map(FeedbackJson::summary).toList();
        return noStore(HttpStatus.OK, tickets);
    }

    @GetMapping("/tickets/{id}")
    public ResponseEntity<?> read(HttpServletRequest request, @PathVariable("id") String id) {
        return noStore(HttpStatus.OK, FeedbackJson.playerDetail(service.read(accountOf(request), ticketId(id))));
    }

    @PostMapping("/tickets")
    public ResponseEntity<?> create(HttpServletRequest request, @RequestBody CreateRequest body) {
        if (!http.isSameOrigin(request)) return originRejected();
        var context = RequestAccountContext.required(request);
        var created = service.create(accountOf(request), context.accountName(), body.kind(), body.title(),
                body.text(), Boolean.TRUE.equals(body.replyInGame()), Boolean.TRUE.equals(body.consent()),
                body.clientInfo());
        return noStore(HttpStatus.CREATED, FeedbackJson.playerDetail(created));
    }

    @PostMapping("/tickets/{id}/messages")
    public ResponseEntity<?> reply(HttpServletRequest request, @PathVariable("id") String id,
                                   @RequestBody MessageRequest body) {
        if (!http.isSameOrigin(request)) return originRejected();
        var message = service.reply(accountOf(request), ticketId(id), body.text());
        return noStore(HttpStatus.CREATED, FeedbackJson.message(message));
    }

    @PostMapping("/tickets/{id}/messages/{messageId}/images")
    public ResponseEntity<?> attach(HttpServletRequest request, @PathVariable("id") String id,
                                    @PathVariable("messageId") String messageId,
                                    @RequestParam(name = "image", required = false) MultipartFile image) {
        if (!http.isSameOrigin(request)) return originRejected();
        UUID imageId = service.attachImage(accountOf(request), ticketId(id), ticketId(messageId), bytesOf(image));
        return noStore(HttpStatus.CREATED, FeedbackJson.id(imageId));
    }

    @GetMapping("/images/{id}")
    public ResponseEntity<?> image(HttpServletRequest request, HttpServletResponse response,
                                   @PathVariable("id") String id) {
        return imageResponse(response, service.image(accountOf(request), imageId(id)));
    }

    @DeleteMapping("/tickets/{id}")
    public ResponseEntity<?> delete(HttpServletRequest request, @PathVariable("id") String id) {
        if (!http.isSameOrigin(request)) return originRejected();
        service.delete(accountOf(request), ticketId(id));
        return noStore(HttpStatus.NO_CONTENT, null);
    }

    @GetMapping("/unread")
    public ResponseEntity<?> unread(HttpServletRequest request) {
        return noStore(HttpStatus.OK, Map.of("count", service.unread(accountOf(request))));
    }

    private static UUID accountOf(HttpServletRequest request) {
        return RequestAccountContext.scopeOf(request).accountId();
    }

    /** A malformed id is the same "not found" as an unknown or foreign one. */
    static UUID ticketId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException malformed) {
            throw new Failure(FeedbackTicketService.Code.NOT_FOUND, "No such ticket");
        }
    }

    static UUID imageId(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException malformed) {
            throw new Failure(FeedbackTicketService.Code.IMAGE_NOT_FOUND, "No such image");
        }
    }

    static byte[] bytesOf(MultipartFile image) {
        if (image == null) throw new Failure(FeedbackTicketService.Code.INVALID_REQUEST, "The image part is missing");
        try {
            return image.getBytes();
        } catch (IOException unreadable) {
            throw new Failure(FeedbackTicketService.Code.INVALID_REQUEST, "The image could not be read");
        }
    }

    /**
     * The stored bytes with the server's own type. The interceptor already set {@code Cache-Control:
     * no-store} on account routes, so the header is replaced on the response, leaving exactly one value.
     */
    static ResponseEntity<?> imageResponse(HttpServletResponse response, FeedbackTicketService.Screenshot shot) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "private, max-age=3600");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(shot.mediaType()))
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox; default-src 'none'")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"screenshot." + shot.extension() + "\"")
                .body(shot.bytes());
    }

    static ResponseEntity<?> originRejected() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new ApiErrorResponse("ORIGIN_REJECTED",
                        "This request did not come from this application's own origin"));
    }

    static ResponseEntity<?> noStore(HttpStatus status, Object body) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }
}
