package api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

public final class Gw2ApiClient {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(TaskDeadline.CONNECT_TIMEOUT).build();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Gw2ApiClient() {}

    // -----------------------
    // Public endpoint (no auth) -> JSON (strict 200/206)
    // -----------------------
    public static JsonNode getPublic(String url) throws IOException, InterruptedException {
        HttpRequest req = jsonGetRequest(url);
        return sendJsonStrict(req, url);
    }

    // -----------------------
    // Authenticated endpoint -> JSON (strict 200/206)
    // -----------------------
    /**
     * GW2 definitively rejected the supplied key (HTTP 401/403). Carries only the request target and
     * status; 429, 5xx, transport failures and malformed payloads are never this type.
     */
    public static final class AuthRejectedException extends RuntimeException {
        public AuthRejectedException(String url, int status) {
            super("GET " + url + " failed: HTTP " + status, null, false, false);
        }
    }

    /** True when {@code failure}, its causes or its suppressed failures include a definitive key rejection. */
    public static boolean isAuthRejection(Throwable failure) {
        return isAuthRejection(failure, 0);
    }

    private static boolean isAuthRejection(Throwable t, int depth) {
        if (t == null || depth > 16) return false;
        if (t instanceof AuthRejectedException) return true;
        if (t.getCause() != t && isAuthRejection(t.getCause(), depth + 1)) return true;
        for (Throwable s : t.getSuppressed()) {
            if (isAuthRejection(s, depth + 1)) return true;
        }
        return false;
    }

    /**
     * Authenticated GET with a caller-supplied transient key (STORY-SYNC-006). Never reads the
     * deployment key; the key is used for this request only and appears in no message.
     */
    public static JsonNode getAuth(String url, String apiKey) throws IOException, InterruptedException {
        return getAuth(url, apiKey, TaskDeadline.REQUEST_TIMEOUT);
    }

    /** As {@link #getAuth(String, String)} with an explicit per-request timeout (short in tests). */
    public static JsonNode getAuth(String url, String apiKey, Duration timeout)
            throws IOException, InterruptedException {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("no transient credential is available for this request");
        }
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + apiKey.trim())
                .timeout(timeout)
                .GET()
                .build();
        // The timeout is bounded over the whole response (headers and body), not only until headers
        // arrive: HttpRequest.timeout() does not cover a body that stalls after its first bytes.
        HttpResponse<String> res = Gw2ApiRequestRecorder.timed(Gw2ApiRequestRecorder.endpointOf(url),
                () -> sendBounded(req, url, timeout), HttpResponse::statusCode);
        // Unlike sendJsonStrict, nothing of the response body is printed or carried into an
        // exception: only the request target and the status code, which classify the failure safely.
        if (!HttpStatus.isOkOrPartial(res.statusCode())) {
            if (res.statusCode() == 401 || res.statusCode() == 403) {
                throw new AuthRejectedException(url, res.statusCode());
            }
            throw new RuntimeException("GET " + url + " failed: HTTP " + res.statusCode());
        }
        try {
            return MAPPER.readTree(res.body());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            // Jackson's message quotes the offending payload text; drop it and the cause.
            throw new IOException("GET " + url + " returned malformed JSON");
        }
    }

    private static HttpResponse<String> sendBounded(HttpRequest req, String url, Duration timeout)
            throws IOException, InterruptedException {
        java.util.concurrent.CompletableFuture<HttpResponse<String>> future =
                CLIENT.sendAsync(req, HttpResponse.BodyHandlers.ofString());
        try {
            return future.get(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            future.cancel(true);
            // Same failure kind as a timed-out public request; names only the target, no cause.
            throw new HttpTimeoutException("GET " + url + " timed out");
        } catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (java.util.concurrent.ExecutionException e) {
            future.cancel(true);
            if (e.getCause() instanceof HttpTimeoutException) {
                throw new HttpTimeoutException("GET " + url + " timed out");
            }
            if (e.getCause() instanceof RuntimeException re) throw re;
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException("GET " + url + " failed");
        }
    }

    // -----------------------
    // "Raw response" helpers (caller decides policy)
    // -----------------------

    /** Public GET returning the raw String response (NO status enforcement here). */
    public static HttpResponse<String> getPublicResponse(String url) throws IOException, InterruptedException {
        HttpRequest req = jsonGetRequest(url);
        return Gw2ApiRequestRecorder.timed(Gw2ApiRequestRecorder.endpointOf(url),
                () -> CLIENT.send(req, HttpResponse.BodyHandlers.ofString()), HttpResponse::statusCode);
    }

    // -----------------------
    // Batch logic
    // -----------------------
    public static JsonNode getPublicArray(String url) throws IOException, InterruptedException {
        JsonNode node = getPublic(url); // strict 200/206
        if (!node.isArray()) {
            throw new RuntimeException("Expected JSON array from url=" + url);
        }
        return node;
    }

    // -----------------------
    // JSON parsing helper
    // -----------------------
    public static JsonNode readJson(String body) {
        try {
            return MAPPER.readTree(body);
        } catch (IOException e) {
            throw new RuntimeException("Invalid JSON body", e);
        }
    }

    // -----------------------
    // Internal: build request + strict send
    // -----------------------
    private static HttpRequest jsonGetRequest(String url) {
        return HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Accept", "application/json")
                .timeout(TaskDeadline.REQUEST_TIMEOUT)
                .GET()
                .build();
    }

    private static JsonNode sendJsonStrict(HttpRequest req, String url)
            throws IOException, InterruptedException {

        HttpResponse<String> res = Gw2ApiRequestRecorder.timed(Gw2ApiRequestRecorder.endpointOf(url),
                () -> CLIENT.send(req, HttpResponse.BodyHandlers.ofString()), HttpResponse::statusCode);

        // Central rule for our "JSON convenience" methods:
        // If you call getPublic()/getAuth(), you only accept 200 or 206.
        HttpStatus.requireOkOrPartial(res.statusCode(), "GET " + url, res.body());

        return MAPPER.readTree(res.body());
    }
}