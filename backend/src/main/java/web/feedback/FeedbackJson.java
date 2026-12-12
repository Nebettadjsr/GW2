package web.feedback;

import application.FeedbackTicketService;
import repo.FeedbackTicketRepository.Image;
import repo.FeedbackTicketRepository.Message;
import repo.FeedbackTicketRepository.Ticket;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the feedback response bodies by hand, so the account GUID, which the rows carry internally,
 * can never be serialized by accident and a tombstone exposes only its tombstone fields.
 */
final class FeedbackJson {
    private FeedbackJson() {}

    static Map<String, Object> summary(Ticket t) {
        Map<String, Object> out = tombstoneFields(t);
        if (isTombstone(t)) {
            out.put("unread", t.unread());
            return out;
        }
        out.put("kind", t.kind());
        out.put("title", t.title());
        out.put("replyInGame", t.replyInGame());
        out.put("unread", t.unread());
        return out;
    }

    /** Player view: the ticket with all messages; a tombstone has no messages. */
    static Map<String, Object> playerDetail(FeedbackTicketService.Detail d) {
        Map<String, Object> out = summary(d.ticket());
        if (!isTombstone(d.ticket())) {
            out.put("createdAt", d.ticket().createdAt());
            out.put("messages", messages(d));
        }
        return out;
    }

    /** Operator view: adds the client info, and the account name only when the player consented. */
    static Map<String, Object> operatorDetail(FeedbackTicketService.Detail d) {
        Map<String, Object> out = playerDetail(d);
        Ticket t = d.ticket();
        if (!isTombstone(t)) {
            out.put("clientInfo", t.clientInfo());
            if (t.replyInGame() && t.accountName() != null) out.put("accountName", t.accountName());
        }
        return out;
    }

    static List<Map<String, Object>> messages(FeedbackTicketService.Detail d) {
        return d.messages().stream()
                .map(m -> message(m, d.images().getOrDefault(m.id(), List.of()))).toList();
    }

    /** A message just posted has no images yet. */
    static Map<String, Object> message(Message m) { return message(m, List.of()); }

    private static Map<String, Object> message(Message m, List<Image> images) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", m.id());
        out.put("author", m.author());
        out.put("text", m.text());
        out.put("systemEvent", m.systemEvent());
        out.put("createdAt", m.createdAt());
        out.put("images", images.stream().map(i -> Map.of("id", i.id(), "width", i.width(), "height", i.height())).toList());
        return out;
    }

    static Map<String, Object> id(UUID id) { return Map.of("id", id); }

    private static boolean isTombstone(Ticket t) { return "DELETED".equals(t.status()); }

    private static Map<String, Object> tombstoneFields(Ticket t) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", t.id());
        out.put("number", t.number());
        out.put("status", t.status());
        out.put("deletedBy", t.deletedBy());
        out.put("lastMessageAt", t.lastMessageAt());
        return out;
    }
}
