package application;

import application.access.AccountAccessService;
import application.access.AccountSessions;
import com.sun.net.httpserver.HttpServer;
import domain.access.AccountGrant;
import domain.access.AccountProof;
import model.AccountScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.AccountSyncStateRepository;
import sync.AccountRefreshGateway;
import sync.AccountSync;
import web.BackgroundTaskServiceTasks;
import web.task.BackgroundTaskService;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;

/** An account refresh whose authenticated source stalls ends failed and frees the account. */
class StalledAuthenticatedRefreshTest {

    private static final String A = "11111111-1111-1111-1111-111111111111";
    private static final String KEY = "stalled-secret-key";

    private final CountDownLatch stall = new CountDownLatch(1);
    private final BackgroundTaskService service = new BackgroundTaskService();
    private final AccountSessions sessions = new AccountSessions(
            Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), 8);
    private HttpServer server;
    private String stallUrl;
    private volatile boolean stallEnabled = true;
    private ScopedAccountRefreshCoordinator coordinator;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            if (stallEnabled) {
                ex.sendResponseHeaders(200, 1_000_000);
                ex.getResponseBody().write('['); // one body byte, then stall mid-body
                ex.getResponseBody().flush();
                try { stall.await(); } catch (InterruptedException ignored) { }
            } else {
                byte[] b = "[]".getBytes();
                ex.sendResponseHeaders(200, b.length);
                ex.getResponseBody().write(b);
            }
            ex.close();
        });
        server.start();
        stallUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v2/account/bank";
        AccountRefreshGateway gateway = new AccountRefreshGateway() {
            @Override public void syncAccountBank(AccountScope s, AccountSync.AuthFetcher f) throws Exception {
                f.get(stallUrl);
            }
        };
        coordinator = new ScopedAccountRefreshCoordinator(
                new AccountRefreshService(gateway), new BackgroundTaskServiceTasks(service),
                new AccountAccessService(key -> new AccountProof(A,
                        Set.of(AccountGrant.ACCOUNT, AccountGrant.INVENTORIES), Set.of(), null), sessions),
                key -> url -> api.Gw2ApiClient.getAuth(url, key, Duration.ofMillis(300)));
    }

    @AfterEach
    void stop() {
        stall.countDown();
        server.stop(0);
        service.close();
    }

    @Test
    void stalledSourceEndsFailedAndASecondRefreshIsAdmitted() throws Exception {
        var s = sessions.establish(new AccountProof(A,
                Set.of(AccountGrant.ACCOUNT, AccountGrant.INVENTORIES), Set.of(), null));
        var first = coordinator.require(s.context(), s.sessionId(), KEY, Set.of(AccountSyncStateRepository.BANK));
        awaitTerminal(first.taskId());

        AccountScope scope = AccountScope.of(A);
        assertTrue(coordinator.lastRefreshFailed(scope, AccountSyncStateRepository.BANK));
        assertFalse(coordinator.isActive(scope));
        String text = String.valueOf(service.find(first.taskId()).orElseThrow().failure())
                + coordinator.lastFailure(scope).orElseThrow();
        assertFalse(text.contains(KEY));

        stallEnabled = false;
        stall.countDown(); // free the server's single handler thread
        var second = coordinator.require(s.context(), s.sessionId(), KEY, Set.of(AccountSyncStateRepository.BANK));
        assertNotEquals(first.taskId(), second.taskId());
        awaitTerminal(second.taskId());
        assertFalse(coordinator.lastRefreshFailed(scope, AccountSyncStateRepository.BANK));
    }

    private void awaitTerminal(String taskId) throws InterruptedException {
        for (int i = 0; i < 500; i++) {
            var task = service.find(taskId);
            if (task.isPresent() && task.get().state().isTerminal()) return;
            Thread.sleep(10);
        }
        fail("task did not finish: " + taskId);
    }
}
