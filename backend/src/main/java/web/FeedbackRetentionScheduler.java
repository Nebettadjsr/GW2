package web;

import application.FeedbackTicketService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.logging.Level;
import java.util.logging.Logger;

/** Daily: removes feedback tickets idle for 90 days and expired post counters. */
@Component
public class FeedbackRetentionScheduler {
    private static final Logger LOG = Logger.getLogger(FeedbackRetentionScheduler.class.getName());

    private final FeedbackTicketService service;

    public FeedbackRetentionScheduler(FeedbackTicketService service) { this.service = service; }

    @Scheduled(fixedDelayString = "${gw2.feedback.retention-interval-ms:86400000}", initialDelay = 120_000)
    public void purge() {
        try {
            service.purgeExpired();
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "feedback retention failed: " + failure.getClass().getSimpleName());
        }
    }
}
