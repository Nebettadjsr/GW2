package sync;

import api.TaskDeadline;

import java.sql.Timestamp;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Fetches the HTTP batches of a Trading Post sync with a bounded concurrency of {@link #CONCURRENCY}.
 *
 * <p>Workers only fetch (the observation time is taken on the worker just before its fetch, together with any
 * per-id or chunk fallbacks). The calling thread owns the database connection: it writes and commits each finished
 * batch, checks the deadline and submits the next batch only while the deadline allows. Batches therefore finish and
 * are written in any order. On a failure, an expired deadline or an interrupt the pool is shut down (in-flight
 * workers are interrupted) and joined before this method returns, so no thread outlives the call.
 */
final class ConcurrentBatches {

    /** Maximum number of HTTP batches in flight at the same time (prices and order books). */
    static final int CONCURRENCY = 4;

    private static final long JOIN_SECONDS = TaskDeadline.REQUEST_SECONDS + 5L;

    private ConcurrentBatches() {}

    @FunctionalInterface
    interface Fetch<R> {
        R fetch(List<Integer> batch, Timestamp observed) throws Exception;
    }

    @FunctionalInterface
    interface Write<R> {
        void write(List<Integer> batch, R fetched, Timestamp observed) throws Exception;
    }

    private record Fetched<R>(List<Integer> batch, Timestamp observed, R result) {}

    static <R> void run(List<List<Integer>> batches, TaskDeadline deadline, Fetch<R> fetch, Write<R> write)
            throws Exception {
        if (batches.isEmpty()) return;
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(CONCURRENCY, batches.size()));
        try {
            CompletionService<Fetched<R>> completion = new ExecutorCompletionService<>(pool);
            int next = 0;
            int inFlight = 0;
            while (next < batches.size() && inFlight < CONCURRENCY) {
                deadline.check();
                submit(completion, batches.get(next++), fetch);
                inFlight++;
            }
            while (inFlight > 0) {
                Fetched<R> done = await(completion.take());
                inFlight--;
                deadline.check();
                write.write(done.batch(), done.result(), done.observed());
                if (next < batches.size()) {
                    deadline.check();
                    submit(completion, batches.get(next++), fetch);
                    inFlight++;
                }
            }
        } finally {
            pool.shutdownNow();
            if (!pool.awaitTermination(JOIN_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("batch workers did not stop");
            }
        }
    }

    private static <R> void submit(CompletionService<Fetched<R>> completion, List<Integer> batch, Fetch<R> fetch) {
        completion.submit(() -> {
            Timestamp observed = new Timestamp(System.currentTimeMillis());
            return new Fetched<>(batch, observed, fetch.fetch(batch, observed));
        });
    }

    private static <R> R await(Future<R> future) throws Exception {
        try {
            return future.get();
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof Exception e) throw e;
            if (cause instanceof Error e) throw e;
            throw ex;
        }
    }
}
