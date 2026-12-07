package application.icons;

import application.DataStoreException;
import domain.icons.IconSource;
import domain.icons.IconSourcePolicy;
import domain.icons.ItemIconUrls;
import infra.icons.IconAcquisition;
import infra.icons.IconAcquisitionResult;
import infra.icons.IconCacheBounds;
import infra.icons.IconStorageException;
import infra.icons.IconStore;
import infra.icons.StoredIcon;
import repo.ItemIconMetadataRepository;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;

/**
 * The application icon-delivery boundary of docs/ARCHITECTURE.md: it decides what one image
 * request may produce, coordinating the persistent filesystem cache, the retained metadata and the
 * upstream adapter behind it. The HTTP controller over it only translates the outcome into a response.
 *
 * <p>The order of steps is the contract, not an implementation detail:
 *
 * <ol>
 *   <li>Validate the route's own values. A malformed route never reaches metadata or the filesystem.</li>
 *   <li>Read the cache. A valid hit is served with no upstream request and no metadata read at all, so
 *       cached icons keep working while the upstream host or the database is unavailable.</li>
 *   <li>On a miss, load the item's retained source and require the key and extension it derives to
 *       equal the requested ones. An unknown item, absent or rejected metadata, and an obsolete or
 *       mismatched key are 404 without any upstream access.</li>
 *   <li>Only then acquire the matched canonical source, which publishes before reporting success.</li>
 * </ol>
 *
 * <p>Because the key is derived from the source, a changed source produces a new key and a new browser
 * URL; an old key keeps serving its original image and can never be handed new-version bytes.
 *
 * <p>Stateless apart from its collaborators, and safe for concurrent requests.
 */
public class IconDelivery {

    private final ItemIconMetadataRepository metadataRepo;
    private final IconStore store;
    private final IconAcquisition acquisition;
    private final repo.BuildMetadataRepository resourceRepo;

    public IconDelivery(ItemIconMetadataRepository metadataRepo, IconStore store, IconAcquisition acquisition) {
        this(metadataRepo, store, acquisition, null);
    }

    public IconDelivery(ItemIconMetadataRepository metadataRepo, IconStore store, IconAcquisition acquisition,
                        repo.BuildMetadataRepository resourceRepo) {
        this.metadataRepo = metadataRepo;
        this.store = store;
        this.acquisition = acquisition;
        this.resourceRepo = resourceRepo;
    }

    /**
     * Delivers a build-reference resource image ({@code /api/resources/{type}/{id}/icon/{key}.{ext}}). Same
     * order as {@link #deliver}: validate the route, serve a valid cache hit with no metadata read, and on
     * a miss verify the retained source of exactly this type and id before the shared acquisition.
     */
    public IconDeliveryResult deliverResource(String rawType, String rawId, String fileName) {
        return deliverResource(rawType, rawId, "icon", fileName);
    }

    public IconDeliveryResult deliverResource(String rawType, String rawId, String image, String fileName) {
        Optional<ResourceIconUrls.ResourceIconRequest> parsed = ResourceIconUrls.parse(rawType, rawId, image, fileName);
        if (parsed.isEmpty()) {
            return new IconDeliveryResult.InvalidRequest("the resource icon route's type, id, key or extension is malformed");
        }
        var request = parsed.get();
        try {
            Optional<StoredIcon> hit = store.find(request.sourceKey(), request.extension());
            if (hit.isPresent()) return delivered(hit.get(), request.extension());
        } catch (IconStorageException storageFailure) {
            return unavailable("icon storage is unavailable");
        }
        if (resourceRepo == null) return new IconDeliveryResult.NotFound("resource images are not configured");
        Optional<String> retained;
        try {
            retained = DataStoreException.translate(() -> request.image().equals("icon")
                    ? resourceRepo.findIconSource(request.type(), request.id())
                    : resourceRepo.findDetailImageSource(request.type(), request.id(), request.image()));
        } catch (DataStoreException metadataUnavailable) {
            return unavailable("icon metadata is unavailable");
        }
        if (retained.isEmpty()) return new IconDeliveryResult.NotFound("no retained icon metadata for this resource");
        return acquireMatching(retained.get(), request.sourceKey(), request.extension(), "resource");
    }

    /**
     * Delivers the image the route names.
     *
     * @param rawItemId the {@code itemId} path segment as text
     * @param fileName  the {@code {sourceKey}.{ext}} path segment
     */
    public IconDeliveryResult deliver(String rawItemId, String fileName) {
        Optional<ItemIconUrls.ItemIconRequest> parsed = ItemIconUrls.parse(rawItemId, fileName);
        if (parsed.isEmpty()) {
            return new IconDeliveryResult.InvalidRequest("the icon route's item id, key or extension is malformed");
        }

        ItemIconUrls.ItemIconRequest request = parsed.get();

        Optional<StoredIcon> hit;
        try {
            hit = store.find(request.sourceKey(), request.extension());
        } catch (IconStorageException storageFailure) {
            return unavailable("icon storage is unavailable");
        }

        if (hit.isPresent()) return delivered(hit.get(), request.extension());

        return acquireForMiss(request);
    }

    private IconDeliveryResult acquireForMiss(ItemIconUrls.ItemIconRequest request) {
        Optional<String> retainedSource;
        try {
            retainedSource = DataStoreException.translate(() -> metadataRepo.findIconSource(request.itemId()));
        } catch (DataStoreException metadataUnavailable) {
            return unavailable("icon metadata is unavailable");
        }

        // The Mystic Forge names its icons from the bundled catalogue, so that source is the second candidate
        // when the retained one is absent or derives another key. The same acceptance and key checks apply.
        Optional<String> catalogueSource = Optional.ofNullable(
                parser.MysticForgeCatalogLoader.bundled().items().get(request.itemId())).map(item -> item.icon());
        if (catalogueSource.isPresent() && !matches(retainedSource, request)
                && matches(catalogueSource, request)) {
            return acquireMatching(catalogueSource.get(), request.sourceKey(), request.extension(), "item");
        }
        if (retainedSource.isEmpty()) {
            return new IconDeliveryResult.NotFound("no retained icon metadata for this item");
        }

        return acquireMatching(retainedSource.get(), request.sourceKey(), request.extension(), "item");
    }

    private static boolean matches(Optional<String> rawSource, ItemIconUrls.ItemIconRequest request) {
        return rawSource.flatMap(IconSourcePolicy::accept)
                .filter(src -> src.sourceKey().equals(request.sourceKey()) && src.extension().equals(request.extension()))
                .isPresent();
    }

    /**
     * The shared miss tail: the retained source must be accepted and derive exactly the requested key and
     * extension (an obsolete or foreign key is answered without any upstream access) before acquisition.
     */
    private IconDeliveryResult acquireMatching(String retainedSource, String sourceKey, String extension,
                                               String subject) {
        Optional<IconSource> source = IconSourcePolicy.accept(retainedSource);
        if (source.isEmpty()) {
            return new IconDeliveryResult.NotFound("the " + subject + "'s retained icon source is not an accepted source");
        }
        if (!source.get().sourceKey().equals(sourceKey) || !source.get().extension().equals(extension)) {
            return new IconDeliveryResult.NotFound("the requested icon key does not match the " + subject + "'s source");
        }
        return switch (acquisition.acquire(source.get())) {
            case IconAcquisitionResult.Available(StoredIcon icon) -> delivered(icon, extension);
            case IconAcquisitionResult.UpstreamMissing ignored ->
                    new IconDeliveryResult.NotFound("the image does not exist upstream");
            case IconAcquisitionResult.Unavailable(String reason) -> unavailable(reason);
        };
    }

    private static IconDeliveryResult delivered(StoredIcon icon, String extension) {
        return new IconDeliveryResult.Delivered(
                icon.bytes(), IconSourcePolicy.contentTypeOf(extension), strongEtag(icon.bytes()));
    }

    private static IconDeliveryResult unavailable(String reason) {
        return new IconDeliveryResult.Unavailable(reason, IconCacheBounds.RETRY_AFTER_SECONDS);
    }

    /**
     * Derived from the stored bytes rather than from the key, so it is a strong validator in the HTTP
     * sense: two responses share it only when their bodies are byte-identical.
     */
    private static String strongEtag(byte[] bytes) {
        MessageDigest sha256;
        try {
            sha256 = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", impossible);
        }

        byte[] digest = sha256.digest(bytes);
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return "\"" + hex + "\"";
    }
}
