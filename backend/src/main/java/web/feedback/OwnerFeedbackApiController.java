package web.feedback;

import application.FeedbackTicketService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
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
import web.access.OwnerAccess;

import java.util.Map;
import java.util.function.Supplier;

import static web.feedback.FeedbackApiController.bytesOf;
import static web.feedback.FeedbackApiController.imageId;
import static web.feedback.FeedbackApiController.imageResponse;
import static web.feedback.FeedbackApiController.noStore;
import static web.feedback.FeedbackApiController.originRejected;
import static web.feedback.FeedbackApiController.ticketId;

/**
 * The operator's view of every feedback ticket. Each route first checks the same origin (state changes
 * only), then the owner session; nothing here is rate limited. The account GUID is never returned and
 * the account name only for a ticket whose player agreed to an in-game reply.
 */
@RestController
@RequestMapping("/api/system/feedback")
public class OwnerFeedbackApiController {

    private final FeedbackTicketService service;
    private final OwnerAccess owner;
    private final AccountAccessHttp http;

    public OwnerFeedbackApiController(FeedbackTicketService service, OwnerAccess owner, AccountAccessHttp http) {
        this.service = service;
        this.owner = owner;
        this.http = http;
    }

    @GetMapping("/tickets")
    public ResponseEntity<?> list(HttpServletRequest request, @RequestParam(name = "status", defaultValue = "all") String status) {
        return guarded(request, false, () -> noStore(HttpStatus.OK,
                service.operatorList(status).stream().map(FeedbackJson::summary).toList()));
    }

    @GetMapping("/tickets/{id}")
    public ResponseEntity<?> read(HttpServletRequest request, @PathVariable("id") String id) {
        return guarded(request, false,
                () -> noStore(HttpStatus.OK, FeedbackJson.operatorDetail(service.operatorRead(ticketId(id)))));
    }

    @PostMapping("/tickets/{id}/messages")
    public ResponseEntity<?> reply(HttpServletRequest request, @PathVariable("id") String id,
                                   @RequestBody FeedbackApiController.MessageRequest body) {
        return guarded(request, true, () -> noStore(HttpStatus.CREATED,
                FeedbackJson.message(service.operatorReply(ticketId(id), body.text()))));
    }

    @PostMapping("/tickets/{id}/close")
    public ResponseEntity<?> close(HttpServletRequest request, @PathVariable("id") String id) {
        return guarded(request, true, () -> {
            service.close(ticketId(id));
            return noStore(HttpStatus.NO_CONTENT, null);
        });
    }

    @PostMapping("/tickets/{id}/reopen")
    public ResponseEntity<?> reopen(HttpServletRequest request, @PathVariable("id") String id) {
        return guarded(request, true, () -> {
            service.reopen(ticketId(id));
            return noStore(HttpStatus.NO_CONTENT, null);
        });
    }

    @DeleteMapping("/tickets/{id}")
    public ResponseEntity<?> delete(HttpServletRequest request, @PathVariable("id") String id) {
        return guarded(request, true, () -> {
            service.operatorDelete(ticketId(id));
            return noStore(HttpStatus.NO_CONTENT, null);
        });
    }

    @PostMapping("/tickets/{id}/messages/{messageId}/images")
    public ResponseEntity<?> attach(HttpServletRequest request, @PathVariable("id") String id,
                                    @PathVariable("messageId") String messageId,
                                    @RequestParam(name = "image", required = false) MultipartFile image) {
        return guarded(request, true, () -> noStore(HttpStatus.CREATED, FeedbackJson.id(
                service.attachImage(null, ticketId(id), ticketId(messageId), bytesOf(image)))));
    }

    @GetMapping("/images/{id}")
    public ResponseEntity<?> image(HttpServletRequest request, HttpServletResponse response,
                                   @PathVariable("id") String id) {
        return guarded(request, false, () -> imageResponse(response, service.image(null, imageId(id))));
    }

    @DeleteMapping("/images/{id}")
    public ResponseEntity<?> removeImage(HttpServletRequest request, @PathVariable("id") String id) {
        return guarded(request, true, () -> {
            service.removeImage(imageId(id));
            return noStore(HttpStatus.NO_CONTENT, null);
        });
    }

    @DeleteMapping("/tickets/{id}/images")
    public ResponseEntity<?> removeAllImages(HttpServletRequest request, @PathVariable("id") String id) {
        return guarded(request, true, () -> {
            service.removeAllImages(ticketId(id));
            return noStore(HttpStatus.NO_CONTENT, null);
        });
    }

    @GetMapping("/unread")
    public ResponseEntity<?> unread(HttpServletRequest request) {
        return guarded(request, false, () -> noStore(HttpStatus.OK, Map.of("count", service.operatorUnread())));
    }

    private ResponseEntity<?> guarded(HttpServletRequest request, boolean changesState,
                                      Supplier<ResponseEntity<?>> action) {
        if (changesState && !http.isSameOrigin(request)) return originRejected();
        var denied = owner.deny(request);
        return denied != null ? denied : action.get();
    }
}
