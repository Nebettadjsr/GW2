package api.tp;

import api.BatchUtils;
import api.Gw2ApiClient;
import api.TaskDeadline;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;

/**
 * Public {@code /v2/commerce/listings} transport (order books). Same conventions as {@link TpPriceApi}: shared
 * bounded 429 retry, optional {@link TaskDeadline}, and an exception for any status but 200/206. Items without
 * listings are absent from the response; the caller decides what that means.
 */
public final class TpListingsApi {

    /** The endpoint accepts at most this many ids per call. */
    public static final int MAX_IDS_PER_CALL = 200;

    private TpListingsApi() {}

    /** Fetches one batch of at most {@link #MAX_IDS_PER_CALL} ids and returns the parsed JSON array. */
    public static JsonNode fetchBatch(List<Integer> batch, TaskDeadline deadline) throws IOException, InterruptedException {
        if (batch.size() > MAX_IDS_PER_CALL) {
            throw new IllegalArgumentException("listings batch exceeds " + MAX_IDS_PER_CALL + " ids: " + batch.size());
        }
        String idsParam = BatchUtils.idsParam(batch);
        if (idsParam.isBlank()) return Gw2ApiClient.readJson("[]");

        String url = TpPriceApi.base + "/v2/commerce/listings?ids=" + idsParam;
        HttpResponse<String> res = TpPriceApi.getWithRetry429(url, deadline);
        int code = res.statusCode();
        // 404 is the API's answer when none of the ids has listings: every requested item is then absent.
        if (code == 404) return Gw2ApiClient.readJson("[]");
        if (code != 200 && code != 206) {
            throw new RuntimeException("TP listings fetch failed: HTTP " + code + " url=" + url);
        }
        JsonNode root = Gw2ApiClient.readJson(res.body());
        if (root == null || !root.isArray()) {
            throw new RuntimeException("TP listings unexpected JSON (not array). url=" + url);
        }
        return root;
    }
}
