package application;

import org.junit.jupiter.api.Test;
import sync.TradingPostPriceRefreshGateway;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Admission of order-book refreshes: non-blocking, coalesced into the active run, one pass per accumulated demand. */
class OrderBookRefreshCoordinatorTest {

    private final FakeBackgroundTasks tasks = new FakeBackgroundTasks();
    private final List<Set<Integer>> passes = new ArrayList<>();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private volatile boolean block;
    private volatile boolean fail;

    private final TradingPostPriceRefreshGateway gateway = new TradingPostPriceRefreshGateway() {
        @Override public void syncOrderBooks(Collection<Integer> itemIds) throws Exception {
            synchronized (passes) { passes.add(new TreeSet<>(itemIds)); }
            if (block) {
                block = false;
                entered.countDown();
                assertTrue(release.await(10, TimeUnit.SECONDS));
            }
            if (fail) throw new java.io.IOException("HTTP 503");
        }
    };
    private final TradingPostRefreshCoordinator coordinator =
            new TradingPostRefreshCoordinator(new TradingPostPriceRefreshService(gateway), tasks);

    @Test
    void admissionDoesNotRunTheFetchOnTheCallersThread() {
        var admission = coordinator.requireOrderBooks(List.of(3, 1));
        assertEquals(TradingPostRefreshCoordinator.REUSE_ADMITTED, admission.reuse());
        assertTrue(passes.isEmpty(), "nothing fetched until the background task runs");
        assertTrue(coordinator.refreshingOrderBooks());
        tasks.run(admission.taskId());
        assertEquals(List.of(Set.of(1, 3)), passes);
        assertFalse(coordinator.refreshingOrderBooks());
        assertEquals(1, coordinator.completedOrderBookPasses());
    }

    @Test
    void overlappingRequestsCoalesceIntoTheActiveRunAndEarnOneFurtherPassForNewIds() throws Exception {
        var first = coordinator.requireOrderBooks(Set.of(1, 2));
        block = true;
        Thread run = new Thread(() -> tasks.run(first.taskId()));
        run.start();
        assertTrue(entered.await(10, TimeUnit.SECONDS));

        var second = coordinator.requireOrderBooks(Set.of(2, 3));
        var third = coordinator.requireOrderBooks(Set.of(3, 4));
        assertEquals(TradingPostRefreshCoordinator.REUSE_COALESCED_INTO_ACTIVE_RUN, second.reuse());
        assertEquals(first.taskId(), third.taskId());
        assertEquals(1, tasks.admittedFor(TradingPostRefreshCoordinator.ORDER_BOOK_OPERATION));

        release.countDown();
        run.join(10_000);
        assertEquals(List.of(Set.of(1, 2), Set.of(2, 3, 4)), passes);
        assertFalse(coordinator.refreshingOrderBooks());
    }

    @Test
    void emptyOrNonPositiveDemandAdmitsNothing() {
        assertEquals(null, coordinator.requireOrderBooks(List.of()).taskId());
        assertEquals(null, coordinator.requireOrderBooks(List.of(0, -4)).taskId());
        assertEquals(0, tasks.admittedFor(TradingPostRefreshCoordinator.ORDER_BOOK_OPERATION));
    }

    @Test
    void failureIsReportedAndLeavesTheCoordinatorReusable() {
        fail = true;
        var admission = coordinator.requireOrderBooks(Set.of(1));
        tasks.runExpectingFailure(admission.taskId());
        assertEquals("ORDER_BOOK_REFRESH_FAILED", coordinator.lastOrderBookFailure().orElseThrow().code());
        assertFalse(coordinator.refreshingOrderBooks());
        fail = false;
        tasks.run(coordinator.requireOrderBooks(Set.of(1)).taskId());
        assertTrue(coordinator.lastOrderBookFailure().isEmpty());
    }

    @Test
    void demandArrivingWhileTheWorkerWaitsToLeaveIsProcessedByThatRun() throws Exception {
        var first = coordinator.requireOrderBooks(Set.of(1));
        block = true;
        Thread run = new Thread(() -> tasks.run(first.taskId()));
        run.start();
        assertTrue(entered.await(10, TimeUnit.SECONDS));

        TradingPostRefreshCoordinator.Admission coalesced;
        synchronized (coordinator) {
            // The worker finishes its pass and must queue for the monitor; we demand while holding it.
            release.countDown();
            while (run.getState() != Thread.State.BLOCKED && run.isAlive()) Thread.onSpinWait();
            coalesced = coordinator.requireOrderBooks(Set.of(2));
        }
        run.join(10_000);
        assertEquals(TradingPostRefreshCoordinator.REUSE_COALESCED_INTO_ACTIVE_RUN, coalesced.reuse());
        assertEquals(List.of(Set.of(1), Set.of(2)), passes);
        assertFalse(coordinator.refreshingOrderBooks());
    }

    @Test
    void demandAfterTheWorkerReleasedStartsANewRunInsteadOfCoalescingIntoAFinishedOne() {
        tasks.run(coordinator.requireOrderBooks(Set.of(1)).taskId());
        var next = coordinator.requireOrderBooks(Set.of(2));
        assertEquals(TradingPostRefreshCoordinator.REUSE_ADMITTED, next.reuse());
        tasks.run(next.taskId());
        assertEquals(List.of(Set.of(1), Set.of(2)), passes);
    }
}
