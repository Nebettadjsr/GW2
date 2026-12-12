package web;

import application.FeedbackTicketService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.logging.Level;
import java.util.logging.Logger;

/** Daily: removes screenshot files that have no database row (left by a crash) and stray temporary files. */
@Component
public class FeedbackImageOrphanScheduler {
    private static final Logger LOG = Logger.getLogger(FeedbackImageOrphanScheduler.class.getName());

    private final FeedbackTicketService service;

    public FeedbackImageOrphanScheduler(FeedbackTicketService service) { this.service = service; }

    @Scheduled(fixedDelayString = "${gw2.feedback.orphan-check-interval-ms:86400000}", initialDelay = 300_000)
    public void removeOrphans() {
        try {
            service.removeOrphanFiles();
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "feedback orphan check failed: " + failure.getClass().getSimpleName());
        }
    }
}
