package sync;

/**
 * Thin instantiable seam over the static {@link AccountSync}/{@link CharacterSync} account-refresh
 * calls. {@code AccountSync} and {@code CharacterSync} are non-instantiable
 * utility classes with no overridable methods, so this gateway exists purely to give
 * {@code application.AccountRefreshService} a replaceable collaborator: a fake subclass
 * substitutes for it in application-layer tests without any live GW2 API or database access.
 */
public class AccountRefreshGateway {

    // Each source fetches outside the
    // database transaction with the supplied operation credential - never the deployment key - and
    // then publishes that one source atomically, so a failure in one leaves the others' already
    // committed publications intact.

    public void syncAccountBank(model.AccountScope scope, AccountSync.AuthFetcher fetcher) throws Exception {
        AccountSync.syncAccountBankImpl(scope, fetcher, this::repairItemMetadata);
    }

    public void syncAccountMaterials(model.AccountScope scope, AccountSync.AuthFetcher fetcher) throws Exception {
        AccountSync.syncAccountMaterialsImpl(scope, fetcher, this::repairItemMetadata);
    }

    public void syncAccountRecipes(model.AccountScope scope, AccountSync.AuthFetcher fetcher) throws Exception {
        AccountSync.syncAccountRecipes(scope, fetcher);
    }

    public void syncAccountWallet(model.AccountScope scope, AccountSync.AuthFetcher fetcher) throws Exception {
        AccountSync.syncAccountWallet(scope, fetcher);
    }

    public void syncAccountLuck(model.AccountScope scope, AccountSync.AuthFetcher fetcher) throws Exception {
        AccountSync.syncAccountLuck(scope, fetcher);
    }

    public void syncCharacterCraftingAndRecipes(model.AccountScope scope, AccountSync.AuthFetcher fetcher)
            throws Exception {
        CharacterSync.syncCharactersCraftingAndRecipes(scope, fetcher, this::repairItemMetadata);
    }

    public void syncCharacterEquipmentTabs(model.AccountScope scope, AccountSync.AuthFetcher fetcher)
            throws Exception {
        CharacterEquipmentTabsSync.sync(scope, fetcher, this::repairItemMetadata, equipmentDetailsSource());
    }

    public void syncCharacterBuildTabs(model.AccountScope scope, AccountSync.AuthFetcher fetcher)
            throws Exception {
        // Metadata repair stays outside the account publication.
        BuildMetadataRepair repair = new BuildMetadataRepair(this::fetchBuildMetadata, java.time.Clock.systemUTC());
        // Shown character first: its metadata is resolved as soon as its build is published, and a
        // failed refresh still repairs what is stored. Metadata that is already cached is not fetched again.
        try {
            CharacterBuildTabsSync.sync(scope, fetcher, () -> repair.repairStored(scope));
        } catch (Exception failed) {
            repair.repairStored(scope);
            throw failed;
        }
        repair.repairStored(scope);
    }

    /** Replaceable public metadata edge (finite timeouts), including for fixture checks. */
    protected com.fasterxml.jackson.databind.JsonNode fetchBuildMetadata(String endpoint, java.util.List<String> ids)
            throws Exception {
        return BuildMetadataRepair.fetchLive(endpoint, ids);
    }

    /** Fetch public metadata before publishing new account IDs, outside the account transaction. */
    private void repairItemMetadata(java.util.Collection<Integer> ids) throws Exception {
        try (java.sql.Connection con = repo.Db.open()) {
            IconSync.repairMissingMetadata(con, ids, this::fetchItemMetadata);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (Exception unavailable) {
            System.out.println("Account item metadata unavailable; retry on the next synchronization: "
                    + unavailable.getClass().getSimpleName());
        }
    }

    /** Replaceable public equipment-details edge (finite timeouts), including for fixture checks. */
    protected EquipmentDetailsSync.Source equipmentDetailsSource() {
        return EquipmentDetailsSync.LIVE;
    }

    /** Replaceable upstream edge, including for full HTTP/database fixture checks. */
    protected com.fasterxml.jackson.databind.JsonNode fetchItemMetadata(java.util.List<Integer> ids) throws Exception {
        return IconSync.fetchItemMetadata(ids);
    }
}
