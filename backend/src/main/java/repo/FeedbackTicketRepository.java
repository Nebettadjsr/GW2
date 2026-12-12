package repo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of feedback tickets, their messages and the post counters. Every statement is prepared;
 * callers own the transaction. Ticket rows hold the account GUID internally only: nothing here
 * returns it to a caller that serializes a response.
 */
public final class FeedbackTicketRepository {

    /** A ticket row; {@code unread} is computed for the side that asked. */
    public record Ticket(UUID id, long number, UUID accountId, String kind, String title, boolean replyInGame,
                         String accountName, String clientInfo, String status, String deletedBy,
                         Instant createdAt, Instant lastMessageAt, boolean unread) {}

    public record Message(UUID id, String author, String text, String systemEvent, Instant createdAt) {}

    /** A post counter row; {@code lastPostAt} is null before the first post of the day. */
    public record Counter(int posts, Instant lastPostAt) {}

    private static final String TICKET_COLUMNS = "t.id, t.number, t.account_id, t.kind, t.title, t.reply_in_game,"
            + " t.account_name, t.client_info, t.status, t.deleted_by, t.created_at, t.last_message_at";

    private static final String USER_UNREAD = "(t.status <> 'DELETED' AND EXISTS (SELECT 1 FROM feedback_message m"
            + " WHERE m.ticket_id = t.id AND m.author IN ('OPERATOR', 'SYSTEM')"
            + " AND (t.user_read_at IS NULL OR m.created_at > t.user_read_at)))";

    private static final String OPERATOR_UNREAD = "((t.status <> 'DELETED' AND EXISTS (SELECT 1 FROM feedback_message m"
            + " WHERE m.ticket_id = t.id AND m.author = 'USER'"
            + " AND (t.operator_read_at IS NULL OR m.created_at > t.operator_read_at)))"
            + " OR (t.status = 'DELETED' AND (t.operator_read_at IS NULL OR t.operator_read_at < t.deleted_at)))";

    // ---- tickets and messages ----

    public void insertTicket(Connection con, UUID id, UUID accountId, String kind, String title, boolean replyInGame,
                             String accountName, String clientInfo, Instant now) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("INSERT INTO feedback_ticket(id, account_id, kind, title,"
                + " reply_in_game, account_name, client_info, status, created_at, last_message_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, 'OPEN', ?, ?)")) {
            ps.setObject(1, id);
            ps.setObject(2, accountId);
            ps.setString(3, kind);
            ps.setString(4, title);
            ps.setBoolean(5, replyInGame);
            ps.setString(6, accountName);
            ps.setString(7, clientInfo);
            ps.setTimestamp(8, Timestamp.from(now));
            ps.setTimestamp(9, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    /** Adds a message and moves the ticket's last activity to {@code now}. */
    public Message insertMessage(Connection con, UUID ticketId, String author, String text, String systemEvent,
                                 Instant now) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement ps = con.prepareStatement("INSERT INTO feedback_message(id, ticket_id, author, text,"
                + " system_event, created_at) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, id);
            ps.setObject(2, ticketId);
            ps.setString(3, author);
            ps.setString(4, text);
            ps.setString(5, systemEvent);
            ps.setTimestamp(6, Timestamp.from(now));
            ps.executeUpdate();
        }
        try (PreparedStatement ps = con.prepareStatement("UPDATE feedback_ticket SET last_message_at = ? WHERE id = ?")) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setObject(2, ticketId);
            ps.executeUpdate();
        }
        return new Message(id, author, text, systemEvent, now);
    }

    /** The ticket, locked for update, only when it belongs to {@code accountId} (null: any owner). */
    public Optional<Ticket> lockTicket(Connection con, UUID id, UUID accountId) throws SQLException {
        String sql = "SELECT " + TICKET_COLUMNS + ", false AS unread FROM feedback_ticket t WHERE t.id = ?"
                + (accountId == null ? "" : " AND t.account_id = ?") + " FOR UPDATE";
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setObject(1, id);
            if (accountId != null) ps.setObject(2, accountId);
            return first(ps);
        }
    }

    public Optional<Ticket> findOwned(Connection con, UUID id, UUID accountId) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("SELECT " + TICKET_COLUMNS + ", " + USER_UNREAD
                + " AS unread FROM feedback_ticket t WHERE t.id = ? AND t.account_id = ?")) {
            ps.setObject(1, id);
            ps.setObject(2, accountId);
            return first(ps);
        }
    }

    public Optional<Ticket> findForOperator(Connection con, UUID id) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("SELECT " + TICKET_COLUMNS + ", " + OPERATOR_UNREAD
                + " AS unread FROM feedback_ticket t WHERE t.id = ?")) {
            ps.setObject(1, id);
            return first(ps);
        }
    }

    public List<Ticket> listOwned(Connection con, UUID accountId) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("SELECT " + TICKET_COLUMNS + ", " + USER_UNREAD
                + " AS unread FROM feedback_ticket t WHERE t.account_id = ? ORDER BY t.last_message_at DESC, t.number DESC")) {
            ps.setObject(1, accountId);
            return all(ps);
        }
    }

    /** @param status {@code OPEN}, {@code CLOSED}, {@code DELETED}, or null for every status */
    public List<Ticket> listForOperator(Connection con, String status) throws SQLException {
        String sql = "SELECT " + TICKET_COLUMNS + ", " + OPERATOR_UNREAD + " AS unread FROM feedback_ticket t"
                + (status == null ? "" : " WHERE t.status = ?") + " ORDER BY t.last_message_at DESC, t.number DESC";
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            if (status != null) ps.setString(1, status);
            return all(ps);
        }
    }

    public List<Message> messages(Connection con, UUID ticketId) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("SELECT id, author, text, system_event, created_at"
                + " FROM feedback_message WHERE ticket_id = ? ORDER BY created_at, id")) {
            ps.setObject(1, ticketId);
            List<Message> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Message(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getTimestamp(5).toInstant()));
                }
            }
            return out;
        }
    }

    /** Raises the read marker to {@code readUpTo}, the newest message the reader was shown; it never moves back. */
    public void markRead(Connection con, UUID ticketId, boolean operatorSide, Instant readUpTo) throws SQLException {
        String column = operatorSide ? "operator_read_at" : "user_read_at";
        try (PreparedStatement ps = con.prepareStatement("UPDATE feedback_ticket SET " + column + " = GREATEST(coalesce(" + column + ", '-infinity'), ?) WHERE id = ?")) {
            ps.setTimestamp(1, Timestamp.from(readUpTo));
            ps.setObject(2, ticketId);
            ps.executeUpdate();
        }
    }

    public void setStatus(Connection con, UUID ticketId, String status) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("UPDATE feedback_ticket SET status = ? WHERE id = ?")) {
            ps.setString(1, status);
            ps.setObject(2, ticketId);
            ps.executeUpdate();
        }
    }

    public int countOpen(Connection con, UUID accountId) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT count(*) FROM feedback_ticket WHERE account_id = ? AND status = 'OPEN'")) {
            ps.setObject(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public int unreadForUser(Connection con, UUID accountId) throws SQLException {
        return count(con, "SELECT count(*) FROM feedback_ticket t WHERE t.account_id = ? AND " + USER_UNREAD, accountId);
    }

    public int unreadForOperator(Connection con) throws SQLException {
        return count(con, "SELECT count(*) FROM feedback_ticket t WHERE " + OPERATOR_UNREAD, null);
    }

    // ---- tombstones and retention ----

    /**
     * Removes a ticket's messages and personal fields and leaves the tombstone. A ticket that is already
     * a tombstone is left unchanged. {@code operatorSeen} marks the deleting operator as having seen it.
     */
    public void tombstone(Connection con, UUID ticketId, String deletedBy, Instant now, boolean operatorSeen)
            throws SQLException {
        deleteMessages(con, "ticket_id = ?", ticketId);
        try (PreparedStatement ps = con.prepareStatement("UPDATE feedback_ticket SET " + TOMBSTONE_SET
                + ", operator_read_at = CASE WHEN ? THEN ? ELSE operator_read_at END"
                + " WHERE id = ? AND status <> 'DELETED'")) {
            ps.setString(1, deletedBy);
            ps.setTimestamp(2, Timestamp.from(now));
            ps.setTimestamp(3, Timestamp.from(now));
            ps.setBoolean(4, operatorSeen);
            ps.setTimestamp(5, Timestamp.from(now));
            ps.setObject(6, ticketId);
            ps.executeUpdate();
        }
    }

    private static final String TOMBSTONE_SET = "status = 'DELETED', deleted_by = ?, deleted_at = ?,"
            + " last_message_at = ?, title = '', client_info = NULL, account_name = NULL";

    /**
     * Account data deletion: every ticket of the account becomes an {@code ACCOUNT_DATA} tombstone (one
     * already deleted keeps its original deleter) and loses the account link; its counters are removed.
     */
    public void tombstoneAccount(Connection con, UUID accountId, Instant now) throws SQLException {
        // Lock in id order first, so a concurrent operator reply (which locks its ticket) cannot slip in.
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT id FROM feedback_ticket WHERE account_id = ? ORDER BY id FOR UPDATE")) {
            ps.setObject(1, accountId);
            ps.executeQuery().close();
        }
        deleteMessages(con, "ticket_id IN (SELECT id FROM feedback_ticket WHERE account_id = ? AND status <> 'DELETED')",
                accountId);
        try (PreparedStatement ps = con.prepareStatement("UPDATE feedback_ticket SET " + TOMBSTONE_SET
                + " WHERE account_id = ? AND status <> 'DELETED'")) {
            ps.setString(1, "ACCOUNT_DATA");
            ps.setTimestamp(2, Timestamp.from(now));
            ps.setTimestamp(3, Timestamp.from(now));
            ps.setObject(4, accountId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = con.prepareStatement("UPDATE feedback_ticket SET account_id = NULL WHERE account_id = ?")) {
            ps.setObject(1, accountId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = con.prepareStatement("DELETE FROM feedback_post_counter WHERE scope_key = ?")) {
            ps.setString(1, accountId.toString());
            ps.executeUpdate();
        }
    }

    /** Removes tickets (tombstones included) whose last activity is before {@code cutoff}; messages cascade. */
    public int purgeOlderThan(Connection con, Instant cutoff) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("DELETE FROM feedback_ticket WHERE last_message_at < ?")) {
            ps.setTimestamp(1, Timestamp.from(cutoff));
            return ps.executeUpdate();
        }
    }

    /** Keeps rows whose last post is still inside the cooldown, so the interval holds across midnight. */
    public int purgeCountersBefore(Connection con, LocalDate day, Instant cooldownStart) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("DELETE FROM feedback_post_counter WHERE utc_day < ?"
                + " AND (last_post_at IS NULL OR last_post_at < ?)")) {
            ps.setObject(1, day);
            ps.setObject(2, java.sql.Timestamp.from(cooldownStart));
            return ps.executeUpdate();
        }
    }

    // ---- post counters ----

    /** Creates the day's row if needed and locks it until the transaction ends. */
    public Counter lockCounter(Connection con, String scopeKey, LocalDate day) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("INSERT INTO feedback_post_counter(scope_key, utc_day, posts)"
                + " VALUES (?, ?, 0) ON CONFLICT DO NOTHING")) {
            ps.setString(1, scopeKey);
            ps.setObject(2, day);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = con.prepareStatement("SELECT posts, last_post_at FROM feedback_post_counter"
                + " WHERE scope_key = ? AND utc_day = ? FOR UPDATE")) {
            ps.setString(1, scopeKey);
            ps.setObject(2, day);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new Counter(rs.getInt(1), instant(rs.getTimestamp(2)));
            }
        }
    }

    /** The scope's most recent post across days, so the interval holds over UTC midnight. */
    public Optional<Instant> lastPostAt(Connection con, String scopeKey) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT max(last_post_at) FROM feedback_post_counter WHERE scope_key = ?")) {
            ps.setString(1, scopeKey);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return Optional.ofNullable(instant(rs.getTimestamp(1)));
            }
        }
    }

    public void recordPost(Connection con, String scopeKey, LocalDate day, Instant now) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("UPDATE feedback_post_counter SET posts = posts + 1,"
                + " last_post_at = ? WHERE scope_key = ? AND utc_day = ?")) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setString(2, scopeKey);
            ps.setObject(3, day);
            ps.executeUpdate();
        }
    }

    // ---- helpers ----

    private static void deleteMessages(Connection con, String where, UUID id) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("DELETE FROM feedback_message WHERE " + where)) {
            ps.setObject(1, id);
            ps.executeUpdate();
        }
    }

    private static int count(Connection con, String sql, UUID id) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            if (id != null) ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static Optional<Ticket> first(PreparedStatement ps) throws SQLException {
        List<Ticket> rows = all(ps);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private static List<Ticket> all(PreparedStatement ps) throws SQLException {
        List<Ticket> out = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(new Ticket(rs.getObject(1, UUID.class), rs.getLong(2), rs.getObject(3, UUID.class),
                        rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getString(7), rs.getString(8),
                        rs.getString(9), rs.getString(10), rs.getTimestamp(11).toInstant(),
                        rs.getTimestamp(12).toInstant(), rs.getBoolean(13)));
            }
        }
        return out;
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
