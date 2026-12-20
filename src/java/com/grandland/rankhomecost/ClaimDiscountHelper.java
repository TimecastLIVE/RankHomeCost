package com.grandland.rankhomecost;

import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.data.EconomyData;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.UUID;

final class ClaimDiscountHelper {

    private ClaimDiscountHelper() {}

    /**
     * Returns true if {@code loc} is inside a non-wilderness, non-admin GriefDefender claim
     * owned by {@code player}, which is not frozen/expired and (when {@code requirePaidUp} is true)
     * has no unpaid property tax debt.
     */
    static boolean isOwnEligibleClaim(Player player, Location loc, boolean requirePaidUp) {
        if (player == null || loc == null) {
            return false;
        }
        World world = loc.getWorld();
        if (world == null) {
            return false;
        }
        Core core = GriefDefender.getCore();
        if (core == null) {
            return false;
        }

        Claim claim = core.getClaimAt(world.getUID(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        if (claim == null || claim.isWilderness() || claim.isAdminClaim()) {
            return false;
        }

        // Walk up to top-level claim if inside a subdivision
        Claim root = claim;
        while (root.getParent() != null && !root.getParent().isWilderness()) {
            root = root.getParent();
        }
        if (root.isAdminClaim()) {
            return false;
        }

        UUID ownerUuid = root.getOwnerUniqueId();
        if (ownerUuid == null || !ownerUuid.equals(player.getUniqueId())) {
            return false;
        }

        if (claim.getData().isExpired() || root.getData().isExpired()) {
            return false;
        }

        if (requirePaidUp) {
            EconomyData claimEcon = claim.getEconomyData();
            if (claimEcon != null && claimEcon.getTaxBalance() > 0.0) {
                return false;
            }
            if (root != claim) {
                EconomyData rootEcon = root.getEconomyData();
                if (rootEcon != null && rootEcon.getTaxBalance() > 0.0) {
                    return false;
                }
            }
        }
        return true;
    }
}
