package com.grandland.rankhomecost;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class RankHomeCostPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final DecimalFormat MONEY_FMT = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.US));

    private String currencySymbol = "⛃";
    private long confirmTimeoutMs = 15_000L;
    private String bypassPermission = "rankhomecost.bypass";
    private List<String> bypassGroups = new ArrayList<>();
    private double defaultCost = 5.0;
    private final LinkedHashMap<String, Double> rankCosts = new LinkedHashMap<>();
    private boolean oneTimeBack = true;
    private boolean blockBackAfterSpawn = true;
    private boolean claimHomeDiscountEnabled = true;
    private double claimHomeDiscountPercent = 15.0;
    private boolean claimHomeDiscountRequirePaidUp = true;
    private boolean crossDimEnabled = true;
    private final Set<String> crossDimExemptFromWorlds = ConcurrentHashMap.newKeySet();
    private final Map<org.bukkit.World.Environment, Double> crossDimEnvMultipliers = new ConcurrentHashMap<>();
    private final Map<String, Double> crossDimWorldMultipliers = new ConcurrentHashMap<>();
    private boolean pvpLockEnabled = true;
    private long pvpLockMs = 60_000L;
    private boolean pvpTagAttacker = true;
    private boolean mobHitLockEnabled = true;
    private long mobHitLockMs = 15_000L;
    private boolean teleportPoofEnabled = true;
    private Particle teleportPoofParticle = Particle.CLOUD;
    private int teleportPoofCount = 16;
    private double teleportPoofMinDistSq = 9.0;
    private final Map<UUID, Long> pvpTaggedUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Long> mobTaggedUntil = new ConcurrentHashMap<>();

    private final Map<UUID, PendingConfirm> pending = new ConcurrentHashMap<>();
    private final Set<UUID> backAllowed = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> suppressBackArmUntil = new ConcurrentHashMap<>();

    // Player teleport (/tpa, /tpahere) requester-pays settings and state
    private boolean tpCostEnabled = true;
    private long tpRequestTimeoutMs = 60_000L;
    private long tpRefundTicks = 300L;
    private record TpRequest(UUID requester, String requesterName, boolean here, long expiresAtMs) {}
    private final Map<UUID, List<TpRequest>> tpRequests = new ConcurrentHashMap<>(); // keyed by target
    private final Map<UUID, Long> lastTeleportMs = new ConcurrentHashMap<>();

    private record PendingConfirm(String normalizedCmd, double cost, long expiresAtMs) {}
    private record RankCostResult(String rankLabel, double cost) {}

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        if (getCommand("homecost") != null) {
            getCommand("homecost").setExecutor(this);
            getCommand("homecost").setTabCompleter(this);
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("RankHomeCost enabled with " + rankCosts.size() + " rank tiers.");
    }

    private void loadSettings() {
        reloadConfig();
        currencySymbol = getConfig().getString("currency-symbol", "⛃");
        confirmTimeoutMs = Math.max(3, getConfig().getInt("confirm-timeout-seconds", 15)) * 1000L;
        bypassPermission = getConfig().getString("bypass-permission", "rankhomecost.bypass");
        bypassGroups = new ArrayList<>();
        for (String g : getConfig().getStringList("bypass-groups")) {
            if (g != null && !g.isBlank()) {
                bypassGroups.add(g.trim().toLowerCase(Locale.ROOT));
            }
        }
        defaultCost = Math.max(0.0, getConfig().getDouble("default-cost", 5.0));

        rankCosts.clear();
        ConfigurationSection sec = getConfig().getConfigurationSection("ranks");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                rankCosts.put(key.toLowerCase(Locale.ROOT), Math.max(0.0, sec.getDouble(key, defaultCost)));
            }
        }
        tpCostEnabled = getConfig().getBoolean("player-teleport.enabled", true);
        tpRequestTimeoutMs = Math.max(10, getConfig().getInt("player-teleport.request-timeout-seconds", 60)) * 1000L;
        tpRefundTicks = Math.max(5, getConfig().getInt("player-teleport.refund-timeout-seconds", 15)) * 20L;
        oneTimeBack = getConfig().getBoolean("back-protection.one-time-use", true);
        blockBackAfterSpawn = getConfig().getBoolean("back-protection.block-after-spawn", true);
        claimHomeDiscountEnabled = getConfig().getBoolean("claim-home-discount.enabled", true);
        claimHomeDiscountPercent = Math.max(0.0, Math.min(100.0, getConfig().getDouble("claim-home-discount.percent", 15.0)));
        claimHomeDiscountRequirePaidUp = getConfig().getBoolean("claim-home-discount.require-paid-up", true);
        crossDimEnabled = getConfig().getBoolean("cross-dimension-home.enabled", true);
        crossDimExemptFromWorlds.clear();
        for (String w : getConfig().getStringList("cross-dimension-home.exempt-from-worlds")) {
            if (w != null && !w.isBlank()) {
                crossDimExemptFromWorlds.add(w.trim().toLowerCase(Locale.ROOT));
            }
        }
        crossDimEnvMultipliers.clear();
        ConfigurationSection envSec = getConfig().getConfigurationSection("cross-dimension-home.environment-multipliers");
        if (envSec != null) {
            for (String key : envSec.getKeys(false)) {
                try {
                    org.bukkit.World.Environment env = org.bukkit.World.Environment.valueOf(key.trim().toUpperCase(Locale.ROOT));
                    crossDimEnvMultipliers.put(env, Math.max(1.0, envSec.getDouble(key, 1.0)));
                } catch (IllegalArgumentException ignored) {
                }
            }
        } else {
            crossDimEnvMultipliers.put(org.bukkit.World.Environment.NETHER, 2.0);
            crossDimEnvMultipliers.put(org.bukkit.World.Environment.THE_END, 2.0);
            crossDimEnvMultipliers.put(org.bukkit.World.Environment.NORMAL, 2.0);
        }
        crossDimWorldMultipliers.clear();
        ConfigurationSection worldSec = getConfig().getConfigurationSection("cross-dimension-home.world-multipliers");
        if (worldSec != null) {
            for (String key : worldSec.getKeys(false)) {
                if (key != null && !key.isBlank()) {
                    crossDimWorldMultipliers.put(key.trim().toLowerCase(Locale.ROOT), Math.max(1.0, worldSec.getDouble(key, 1.0)));
                }
            }
        }
        pvpLockEnabled = getConfig().getBoolean("combat-teleport-lock.pvp-enabled", true);
        pvpLockMs = Math.max(0, getConfig().getInt("combat-teleport-lock.pvp-cooldown-seconds", 60)) * 1000L;
        pvpTagAttacker = getConfig().getBoolean("combat-teleport-lock.tag-attacker", true);
        mobHitLockEnabled = getConfig().getBoolean("combat-teleport-lock.mob-hit-enabled", true);
        mobHitLockMs = Math.max(0, getConfig().getInt("combat-teleport-lock.mob-hit-cooldown-seconds", 15)) * 1000L;
        teleportPoofEnabled = getConfig().getBoolean("teleport-poof.enabled", true);
        String pName = getConfig().getString("teleport-poof.particle", "POOF");
        teleportPoofParticle = resolvePoofParticle(pName);
        teleportPoofCount = Math.max(1, Math.min(60, getConfig().getInt("teleport-poof.count", 16)));
        double minD = Math.max(0.5, getConfig().getDouble("teleport-poof.min-distance", 3.0));
        teleportPoofMinDistSq = minD * minD;
    }

    private static Particle resolvePoofParticle(String preferred) {
        for (String candidate : new String[]{preferred, "POOF", "EXPLOSION_NORMAL", "CLOUD"}) {
            if (candidate == null || candidate.isBlank()) continue;
            try {
                return Particle.valueOf(candidate.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return Particle.CLOUD;
    }

    private Economy getEconomy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp != null ? rsp.getProvider() : null;
    }

    private boolean isBypassed(Player player) {
        if (bypassPermission != null && !bypassPermission.isBlank() && player.hasPermission(bypassPermission)) {
            return true;
        }
        if (player.hasPermission("cmi.costbypass.home")) {
            return true;
        }
        for (String group : bypassGroups) {
            if (player.hasPermission("group." + group)) {
                return true;
            }
        }
        return false;
    }

    private Object getCmiUser(Player player) {
        try {
            Class<?> cmiCls = Class.forName("com.Zrips.CMI.CMI");
            Method getInstance = cmiCls.getMethod("getInstance");
            Object cmi = getInstance.invoke(null);
            if (cmi == null) return null;
            Object pm = cmi.getClass().getMethod("getPlayerManager").invoke(cmi);
            if (pm == null) return null;
            return pm.getClass().getMethod("getUser", Player.class).invoke(pm, player);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String getCmiRankName(Object cmiUser) {
        if (cmiUser == null) return null;
        try {
            Object rank = cmiUser.getClass().getMethod("getRank").invoke(cmiUser);
            if (rank == null) return null;
            Object name = rank.getClass().getMethod("getName").invoke(rank);
            return name != null ? name.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, ?> getCmiHomes(Object cmiUser) {
        if (cmiUser == null) return null;
        try {
            Object homes = cmiUser.getClass().getMethod("getHomes").invoke(cmiUser);
            if (homes instanceof Map<?, ?> map) {
                return (Map<String, ?>) map;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private Location resolveHomeLocation(Map<String, ?> homes, String homeArg) {
        if (homes == null || homes.isEmpty()) {
            return null;
        }
        Object homeObj = null;
        if (homeArg != null && !homeArg.isEmpty()) {
            for (Map.Entry<String, ?> e : homes.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(homeArg)) {
                    homeObj = e.getValue();
                    break;
                }
            }
        } else {
            for (Map.Entry<String, ?> e : homes.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase("home")) {
                    homeObj = e.getValue();
                    break;
                }
            }
            if (homeObj == null) {
                homeObj = homes.values().iterator().next();
            }
        }
        if (homeObj == null) {
            return null;
        }
        if (homeObj instanceof Location loc) {
            return loc;
        }
        for (String methodName : new String[]{"getLoc", "getLocation", "getBukkitLoc"}) {
            try {
                Object res = homeObj.getClass().getMethod(methodName).invoke(homeObj);
                if (res instanceof Location loc) {
                    return loc;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private boolean qualifiesForClaimHomeDiscount(Player player, Location homeLoc) {
        if (!claimHomeDiscountEnabled || claimHomeDiscountPercent <= 0.0 || homeLoc == null) {
            return false;
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("GriefDefender")) {
            return false;
        }
        try {
            return ClaimDiscountHelper.isOwnEligibleClaim(player, homeLoc, claimHomeDiscountRequirePaidUp);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private double applyClaimDiscount(double baseCost) {
        double discounted = baseCost * (1.0 - claimHomeDiscountPercent / 100.0);
        return Math.max(0.0, Math.round(discounted * 100.0) / 100.0);
    }

    private String formatDiscountPct() {
        if (Math.abs(claimHomeDiscountPercent - Math.rint(claimHomeDiscountPercent)) < 0.001) {
            return String.valueOf((int) Math.rint(claimHomeDiscountPercent));
        }
        return String.format(Locale.US, "%.1f", claimHomeDiscountPercent);
    }

    private String formatMultiplier(double mult) {
        if (Math.abs(mult - Math.rint(mult)) < 0.001) {
            return String.valueOf((int) Math.rint(mult)) + "×";
        }
        return String.format(Locale.US, "%.2f", mult).replaceAll("0+$", "").replaceAll("\\.$", "") + "×";
    }

    private String friendlyWorldLabel(org.bukkit.World world) {
        if (world == null) return "another dimension";
        return switch (world.getEnvironment()) {
            case NETHER -> "the Nether";
            case THE_END -> "the End";
            default -> world.getName();
        };
    }

    private double resolveCrossDimensionMultiplier(Player player, Location homeLoc) {
        if (!crossDimEnabled || homeLoc == null || homeLoc.getWorld() == null) {
            return 1.0;
        }
        org.bukkit.World from = player.getWorld();
        org.bukkit.World to = homeLoc.getWorld();
        if (from.getName().equalsIgnoreCase(to.getName())) {
            return 1.0;
        }
        String fromLower = from.getName().toLowerCase(Locale.ROOT);
        if (crossDimExemptFromWorlds.contains(fromLower)) {
            return 1.0;
        }
        Double override = crossDimWorldMultipliers.get(fromLower);
        if (override != null) {
            return Math.max(1.0, override);
        }
        return Math.max(1.0, crossDimEnvMultipliers.getOrDefault(from.getEnvironment(), 1.0));
    }

    private String buildHomeModifierTag(double dimMult, org.bukkit.World fromWorld, boolean discounted) {
        List<String> parts = new ArrayList<>();
        if (dimMult > 1.001) {
            parts.add(formatMultiplier(dimMult) + " cross-dimension");
        }
        if (discounted) {
            parts.add(formatDiscountPct() + "% landowner discount");
        }
        return parts.isEmpty() ? "" : " (" + String.join(", ", parts) + ")";
    }

    private RankCostResult resolveCost(Player player, Object cmiUser) {
        String cmiRank = getCmiRankName(cmiUser);
        if (cmiRank != null && !cmiRank.isBlank()) {
            String key = cmiRank.toLowerCase(Locale.ROOT);
            Double mapped = rankCosts.get(key);
            if (mapped != null) {
                return new RankCostResult(capitalize(key), mapped);
            }
        }
        for (Map.Entry<String, Double> entry : rankCosts.entrySet()) {
            if (player.hasPermission("group." + entry.getKey())) {
                return new RankCostResult(capitalize(entry.getKey()), entry.getValue());
            }
        }
        return new RankCostResult("Peasant", defaultCost);
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase(Locale.ROOT);
    }

    /**
     * Parses /home, /cmi home, /cmi:home, or /cmi:cmi home.
     * Returns null if not a home teleport command; otherwise returns the optional home name argument ("" if none).
     */
    private String parseHomeCommandArg(String rawMessage) {
        String trimmed = rawMessage.trim();
        if (!trimmed.startsWith("/")) return null;
        String[] parts = trimmed.substring(1).split("\\s+");
        if (parts.length == 0) return null;

        String cmd0 = parts[0].toLowerCase(Locale.ROOT);
        int argStart;
        if (cmd0.equals("home") || cmd0.equals("cmi:home")) {
            argStart = 1;
        } else if ((cmd0.equals("cmi") || cmd0.equals("cmi:cmi")) && parts.length >= 2
                && parts[1].equalsIgnoreCase("home")) {
            argStart = 2;
        } else {
            return null;
        }

        for (int i = argStart; i < parts.length; i++) {
            if (!parts[i].startsWith("-")) {
                return parts[i];
            }
        }
        return "";
    }

    /** Returns {baseCommand, arg1, arg2...} with /cmi and cmi: prefixes stripped, or null. */
    private String[] normalizeCommand(String raw) {
        String t = raw.trim();
        if (!t.startsWith("/")) return null;
        String[] parts = t.substring(1).split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return null;
        String c = parts[0].toLowerCase(Locale.ROOT);
        if (c.startsWith("cmi:")) c = c.substring(4);
        int skip = 1;
        if (c.equals("cmi") && parts.length >= 2) {
            c = parts[1].toLowerCase(Locale.ROOT);
            skip = 2;
        }
        String[] args = Arrays.copyOfRange(parts, Math.min(skip, parts.length), parts.length);
        String[] out = new String[args.length + 1];
        out[0] = c;
        System.arraycopy(args, 0, out, 1, args.length);
        return out;
    }

    /** Handles /tpa, /tpahere (record + pre-check), /tpaccept (charge requester), /tpdeny. Returns true if the event was consumed. */
    private boolean handleTpCommand(PlayerCommandPreprocessEvent event, Player player, String raw) {
        String[] n = normalizeCommand(raw);
        if (n == null) return false;
        String base = n[0];
        boolean isHere = base.equals("tpahere");
        boolean isTpa = base.equals("tpa") || base.equals("call");

        if (isTpa || isHere) {
            if (n.length < 2) return false;
            if (!player.hasPermission(isHere ? "cmi.command.tpahere" : "cmi.command.tpa")) return false;
            Player target = Bukkit.getPlayerExact(n[1]);
            if (target == null || target.getUniqueId().equals(player.getUniqueId())) return false;
            if (isBypassed(player)) return false;
            Economy econ = getEconomy();
            if (econ == null) return false;
            RankCostResult res = resolveCost(player, getCmiUser(player));
            double cost = res.cost();
            if (cost <= 0.0) return false;
            String fmt = MONEY_FMT.format(cost) + currencySymbol;
            if (!econ.has(player, cost)) {
                event.setCancelled(true);
                player.sendMessage(ChatColor.RED + "Not enough money! A player teleport costs "
                        + ChatColor.YELLOW + fmt + ChatColor.RED + " (" + res.rankLabel() + " rank).");
                return true;
            }
            List<TpRequest> list = tpRequests.computeIfAbsent(target.getUniqueId(), k -> new CopyOnWriteArrayList<>());
            list.removeIf(r -> r.requester().equals(player.getUniqueId()));
            list.add(new TpRequest(player.getUniqueId(), player.getName(), isHere,
                    System.currentTimeMillis() + tpRequestTimeoutMs));
            player.sendMessage(ChatColor.GOLD + "[Teleport] " + ChatColor.GRAY + "You'll be charged "
                    + ChatColor.YELLOW + fmt + ChatColor.GRAY + " only if " + ChatColor.WHITE + target.getName()
                    + ChatColor.GRAY + " accepts.");
            return false;
        }

        if (base.equals("tpdeny") || base.equals("tpno")) {
            List<TpRequest> list = tpRequests.get(player.getUniqueId());
            if (list != null && !list.isEmpty()) {
                TpRequest pick = pickRequest(list, n);
                if (pick != null) list.remove(pick);
            }
            return false;
        }

        if (base.equals("tpaccept") || base.equals("tpyes")) {
            List<TpRequest> list = tpRequests.get(player.getUniqueId());
            if (list == null) return false;
            long now = System.currentTimeMillis();
            list.removeIf(r -> r.expiresAtMs() < now);
            if (list.isEmpty()) return false;
            TpRequest req = pickRequest(list, n);
            if (req == null) return false;
            Player requester = Bukkit.getPlayer(req.requester());
            if (requester == null || !requester.isOnline()) {
                list.remove(req);
                return false;
            }
            if (isBypassed(requester)) {
                list.remove(req);
                return false;
            }
            Economy econ = getEconomy();
            if (econ == null) return false;
            RankCostResult res = resolveCost(requester, getCmiUser(requester));
            double cost = res.cost();
            if (cost <= 0.0) {
                list.remove(req);
                return false;
            }
            String fmt = MONEY_FMT.format(cost) + currencySymbol;
            if (!econ.has(requester, cost)) {
                event.setCancelled(true);
                list.remove(req);
                requester.sendMessage(ChatColor.RED + "Teleport cancelled — you can't afford the "
                        + ChatColor.YELLOW + fmt + ChatColor.RED + " fee.");
                player.sendMessage(ChatColor.RED + req.requesterName() + " can't afford the teleport fee, so it was cancelled.");
                return true;
            }
            EconomyResponse resp = econ.withdrawPlayer(requester, cost);
            if (!resp.transactionSuccess()) {
                event.setCancelled(true);
                list.remove(req);
                requester.sendMessage(ChatColor.RED + "Payment failed: " + resp.errorMessage);
                return true;
            }
            list.remove(req);
            recordActivityReport(requester.getUniqueId(), requester.getName(), "teleport", "fee",
                    "Teleports", req.here() ? "/tpahere" : "/tpa", 1, -cost, cost, cost,
                    res.rankLabel() + " teleport fee");
            requester.sendMessage(ChatColor.GOLD + "[Teleport] " + ChatColor.GRAY + "Charged "
                    + ChatColor.YELLOW + fmt + ChatColor.GRAY + " (" + res.rankLabel() + " rank).");

            UUID mover = req.here() ? player.getUniqueId() : requester.getUniqueId();
            UUID payer = requester.getUniqueId();
            long acceptedAt = now;
            Bukkit.getScheduler().runTaskLater(this, () -> {
                Long last = lastTeleportMs.get(mover);
                if (last == null || last < acceptedAt) {
                    Economy e2 = getEconomy();
                    if (e2 != null) {
                        org.bukkit.OfflinePlayer offPayer = Bukkit.getOfflinePlayer(payer);
                        e2.depositPlayer(offPayer, cost);
                        recordActivityReport(payer, offPayer.getName() != null ? offPayer.getName() : "Player",
                                "teleport", "refund", "Teleports", req.here() ? "/tpahere" : "/tpa", 1, cost, cost, 0.0,
                                "Failed teleport auto-refund");
                        Player p = Bukkit.getPlayer(payer);
                        if (p != null) {
                            p.sendMessage(ChatColor.GOLD + "[Teleport] " + ChatColor.GRAY
                                    + "Teleport didn't happen — refunded " + ChatColor.YELLOW + fmt + ChatColor.GRAY + ".");
                        }
                    }
                }
            }, tpRefundTicks);
            return false;
        }
        return false;
    }

    private TpRequest pickRequest(List<TpRequest> list, String[] normalizedArgs) {
        if (normalizedArgs.length >= 2) {
            for (int i = list.size() - 1; i >= 0; i--) {
                if (list.get(i).requesterName().equalsIgnoreCase(normalizedArgs[1])) return list.get(i);
            }
            return null;
        }
        return list.isEmpty() ? null : list.get(list.size() - 1);
    }

    private boolean isBackCommand(String rawMessage) {
        String trimmed = rawMessage.trim();
        if (!trimmed.startsWith("/")) return false;
        String[] parts = trimmed.substring(1).split("\\s+");
        if (parts.length == 0) return false;
        String cmd0 = parts[0].toLowerCase(Locale.ROOT);
        if (cmd0.equals("back") || cmd0.equals("cback") || cmd0.equals("cmi:back") || cmd0.equals("cmi:cback")) {
            return true;
        }
        return (cmd0.equals("cmi") || cmd0.equals("cmi:cmi")) && parts.length >= 2
                && (parts[1].equalsIgnoreCase("back") || parts[1].equalsIgnoreCase("cback"));
    }

    private boolean isSpawnCommand(String rawMessage) {
        String trimmed = rawMessage.trim();
        if (!trimmed.startsWith("/")) return false;
        String[] parts = trimmed.substring(1).split("\\s+");
        if (parts.length == 0) return false;
        String cmd0 = parts[0].toLowerCase(Locale.ROOT);
        if (cmd0.equals("spawn") || cmd0.equals("cmi:spawn")) {
            return true;
        }
        return (cmd0.equals("cmi") || cmd0.equals("cmi:cmi")) && parts.length >= 2
                && parts[1].equalsIgnoreCase("spawn");
    }

    private void clearCmiBackLocation(Player player) {
        Object cmiUser = getCmiUser(player);
        if (cmiUser == null) return;
        try {
            Method m = cmiUser.getClass().getMethod("setLastTeleportLocation", Location.class);
            m.invoke(cmiUser, new Object[]{null});
        } catch (Throwable ignored) {
        }
    }

    private Player resolvePlayerAttacker(Entity damager) {
        if (damager instanceof Player p) {
            return p;
        }
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player shooter) {
            return shooter;
        }
        if (damager instanceof Tameable tame && tame.getOwner() instanceof Player owner) {
            return owner;
        }
        return null;
    }

    private Mob resolveMobAttacker(Entity damager) {
        if (damager instanceof Mob mob) {
            return mob;
        }
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Mob mob) {
            return mob;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getFinalDamage() <= 0.0) {
            return;
        }
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        long now = System.currentTimeMillis();
        Player attacker = resolvePlayerAttacker(event.getDamager());
        if (attacker != null && !attacker.getUniqueId().equals(victim.getUniqueId())) {
            if (pvpLockEnabled && pvpLockMs > 0L) {
                long until = now + pvpLockMs;
                pvpTaggedUntil.put(victim.getUniqueId(), until);
                if (pvpTagAttacker) {
                    pvpTaggedUntil.put(attacker.getUniqueId(), until);
                }
            }
            return;
        }
        if (mobHitLockEnabled && mobHitLockMs > 0L && resolveMobAttacker(event.getDamager()) != null) {
            mobTaggedUntil.put(victim.getUniqueId(), now + mobHitLockMs);
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        UUID uid = event.getEntity().getUniqueId();
        pvpTaggedUntil.remove(uid);
        mobTaggedUntil.remove(uid);
    }

    private boolean isTeleportCommand(String rawMsg) {
        String[] n = normalizeCommand(rawMsg);
        if (n == null || n.length == 0) {
            return false;
        }
        String base = n[0];
        return switch (base) {
            case "home", "spawn", "warp", "back", "tpa", "call", "tpahere", "tpaccept",
                 "resource", "quarry", "extract", "extraction", "raid", "miningworld" -> true;
            case "party", "p" -> n.length >= 2 && n[1].equalsIgnoreCase("summon");
            default -> false;
        };
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onUtilityCommandPre(PlayerCommandPreprocessEvent event) {
        String[] n = normalizeCommand(event.getMessage());
        if (n == null || n.length == 0) {
            return;
        }
        String base = n[0];
        String src;
        String label;
        switch (base) {
            case "echest", "enderchest", "ender", "ec" -> {
                src = "echest";
                label = "/echest";
            }
            case "craft", "wb", "workbench" -> {
                src = "utility";
                label = "/craft";
            }
            default -> {
                return;
            }
        }
        Economy econ = getEconomy();
        if (econ == null) {
            return;
        }
        Player player = event.getPlayer();
        double beforeBal = econ.getBalance(player);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!player.isOnline()) {
                return;
            }
            double charged = Math.round((beforeBal - econ.getBalance(player)) * 100.0) / 100.0;
            if (charged >= 0.5 && charged <= 500.0) {
                recordActivityReport(player.getUniqueId(), player.getName(), src, "fee",
                        "State Utilities", label, 1, -charged, charged, charged, "CMI utility command fee");
            }
        }, 2L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String rawMsg = event.getMessage().trim();
        Player player = event.getPlayer();

        // Combat & hit-by-mob teleport lock runs BEFORE any fee prompt or charge
        if (isTeleportCommand(rawMsg) && !isBypassed(player)) {
            if (pvpLockEnabled) {
                Long until = pvpTaggedUntil.get(player.getUniqueId());
                if (until != null) {
                    long remMs = until - System.currentTimeMillis();
                    if (remMs > 0L) {
                        long remSec = (remMs + 999L) / 1000L;
                        event.setCancelled(true);
                        player.sendMessage(ChatColor.RED + "You were recently hit by a player! Wait "
                                + ChatColor.YELLOW + remSec + "s " + ChatColor.RED + "before teleporting.");
                        return;
                    }
                    pvpTaggedUntil.remove(player.getUniqueId(), until);
                }
            }
            if (mobHitLockEnabled) {
                Long until = mobTaggedUntil.get(player.getUniqueId());
                if (until != null) {
                    long remMs = until - System.currentTimeMillis();
                    if (remMs > 0L) {
                        long remSec = (remMs + 999L) / 1000L;
                        event.setCancelled(true);
                        player.sendMessage(ChatColor.RED + "You were recently hit by a mob! Wait "
                                + ChatColor.YELLOW + remSec + "s " + ChatColor.RED + "before teleporting.");
                        return;
                    }
                    mobTaggedUntil.remove(player.getUniqueId(), until);
                }
            }
        }

        if (tpCostEnabled && handleTpCommand(event, player, rawMsg)) {
            return;
        }

        if (blockBackAfterSpawn && isSpawnCommand(rawMsg) && !isBypassed(player)) {
            UUID uuid = player.getUniqueId();
            backAllowed.remove(uuid);
            suppressBackArmUntil.put(uuid, System.currentTimeMillis() + 5_000L);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (player.isOnline()) {
                    clearCmiBackLocation(player);
                }
            }, 2L);
            return;
        }

        if (oneTimeBack && isBackCommand(rawMsg) && !isBypassed(player)) {
            if (!player.hasPermission("cmi.command.back")) {
                return;
            }
            UUID uuid = player.getUniqueId();
            if (!backAllowed.remove(uuid)) {
                event.setCancelled(true);
                player.sendMessage(ChatColor.RED + "No /back available! "
                        + ChatColor.GRAY + "/back is one-time use per teleport"
                        + (blockBackAfterSpawn ? " (and is not saved after /spawn)." : "."));
                return;
            }
            suppressBackArmUntil.put(uuid, System.currentTimeMillis() + 5_000L);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (player.isOnline()) {
                    clearCmiBackLocation(player);
                }
            }, 2L);
            return;
        }

        String homeArg = parseHomeCommandArg(rawMsg);
        if (homeArg == null) {
            return;
        }

        if (isBypassed(player)) {
            return;
        }
        if (!player.hasPermission("cmi.command.home")) {
            return;
        }

        Economy econ = getEconomy();
        if (econ == null) {
            return;
        }

        Object cmiUser = getCmiUser(player);
        Map<String, ?> homes = getCmiHomes(cmiUser);
        if (homes != null) {
            if (homes.isEmpty()) {
                // Let CMI tell the player they have no home set without prompting or charging
                return;
            }
            if (!homeArg.isEmpty()) {
                boolean matched = false;
                for (String key : homes.keySet()) {
                    if (key != null && key.equalsIgnoreCase(homeArg)) {
                        matched = true;
                        break;
                    }
                }
                if (!matched) {
                    // Let CMI handle unknown home / other-player argument without charging
                    return;
                }
            }
        }

        RankCostResult resolved = resolveCost(player, cmiUser);
        Location homeLoc = resolveHomeLocation(homes, homeArg);
        double dimMult = resolveCrossDimensionMultiplier(player, homeLoc);
        double scaledCost = Math.round(resolved.cost() * dimMult * 100.0) / 100.0;
        boolean discounted = qualifiesForClaimHomeDiscount(player, homeLoc);
        double cost = discounted ? applyClaimDiscount(scaledCost) : scaledCost;
        if (cost <= 0.0) {
            return;
        }

        String modifierTag = buildHomeModifierTag(dimMult, player.getWorld(), discounted);
        String formattedCost = MONEY_FMT.format(cost) + currencySymbol;
        if (!econ.has(player, cost)) {
            event.setCancelled(true);
            pending.remove(player.getUniqueId());
            player.sendMessage(ChatColor.RED + "Not enough money! Teleporting home costs "
                    + ChatColor.YELLOW + formattedCost + ChatColor.RED + " (" + resolved.rankLabel() + " rank"
                    + (dimMult > 1.001 ? ", " + formatMultiplier(dimMult) + " cross-dimension" : "")
                    + (discounted ? ", " + formatDiscountPct() + "% landowner discount" : "") + ").");
            return;
        }

        long now = System.currentTimeMillis();
        String normCmd = rawMsg.toLowerCase(Locale.ROOT);
        PendingConfirm existing = pending.get(player.getUniqueId());
        if (existing != null && now <= existing.expiresAtMs()
                && existing.normalizedCmd().equals(normCmd)
                && Math.abs(existing.cost() - cost) < 0.001) {
            pending.remove(player.getUniqueId());
            EconomyResponse resp = econ.withdrawPlayer(player, cost);
            if (!resp.transactionSuccess()) {
                event.setCancelled(true);
                player.sendMessage(ChatColor.RED + "Payment failed: " + resp.errorMessage);
                return;
            }
            player.sendMessage(ChatColor.GOLD + "Charged " + ChatColor.YELLOW + formattedCost
                    + ChatColor.GOLD + " for " + ChatColor.YELLOW + "/home"
                    + (modifierTag.isEmpty() ? "" : (dimMult > 1.001 ? ChatColor.LIGHT_PURPLE : ChatColor.GREEN) + modifierTag)
                    + ChatColor.GOLD + ".");
            String detailNote = resolved.rankLabel()
                    + (dimMult > 1.001 ? " (" + formatMultiplier(dimMult) + " " + player.getWorld().getName() + ")" : "")
                    + (discounted ? " (claim discount)" : "");
            recordActivityReport(player.getUniqueId(), player.getName(), "teleport", "fee",
                    "Teleports", "/home", 1, -cost, cost, cost, detailNote);
            return;
        }

        event.setCancelled(true);
        pending.put(player.getUniqueId(), new PendingConfirm(normCmd, cost, now + confirmTimeoutMs));

        TextComponent prompt = new TextComponent(
                ChatColor.GOLD + "This command cost is "
                + ChatColor.YELLOW + formattedCost
                + (modifierTag.isEmpty() ? "" : (dimMult > 1.001 ? ChatColor.LIGHT_PURPLE : ChatColor.GREEN) + modifierTag)
                + ChatColor.GOLD + " repeat it or click here to confirm");
        prompt.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, rawMsg));
        prompt.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(
                ChatColor.YELLOW + "Click to teleport home for " + formattedCost + " (" + resolved.rankLabel() + " rank"
                + (dimMult > 1.001 ? ", " + formatMultiplier(dimMult) + " cross-dimension" : "")
                + (discounted ? ", " + formatDiscountPct() + "% landowner discount" : "") + ")")));
        player.spigot().sendMessage(prompt);
    }

    private boolean isPlayerVanished(Player player) {
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return true;
        }
        if (player.hasMetadata("vanished")) {
            for (var mv : player.getMetadata("vanished")) {
                if (mv.asBoolean()) return true;
            }
        }
        Object cmiUser = getCmiUser(player);
        if (cmiUser != null) {
            try {
                Object v = cmiUser.getClass().getMethod("isVanished").invoke(cmiUser);
                if (Boolean.TRUE.equals(v)) return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private boolean isCmiTeleportHandlerInStack() {
        for (StackTraceElement el : Thread.currentThread().getStackTrace()) {
            if (el.getClassName().startsWith("com.Zrips.CMI.Modules.Teleportations.TeleportHandler")) {
                return true;
            }
        }
        return false;
    }

    private void spawnPoofAt(Location loc) {
        if (loc == null || loc.getWorld() == null) return;
        loc.getWorld().spawnParticle(
                teleportPoofParticle,
                loc.getX(), loc.getY() + 0.9, loc.getZ(),
                teleportPoofCount,
                0.28, 0.45, 0.28,
                0.03
        );
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        Location from = event.getFrom();
        Location to = event.getTo();
        PlayerTeleportEvent.TeleportCause cause = event.getCause();

        if (teleportPoofEnabled && to != null
                && cause != PlayerTeleportEvent.TeleportCause.DISMOUNT
                && cause != PlayerTeleportEvent.TeleportCause.EXIT_BED
                && cause != PlayerTeleportEvent.TeleportCause.SPECTATE
                && !isPlayerVanished(player)) {
            boolean farEnough = from.getWorld() == null
                    || from.getWorld() != to.getWorld()
                    || from.distanceSquared(to) >= teleportPoofMinDistSq;
            if (farEnough && !isCmiTeleportHandlerInStack()) {
                final Location depLoc = from.clone();
                final Location arrLoc = to.clone();
                spawnPoofAt(depLoc);
                Bukkit.getScheduler().runTaskLater(this, () -> {
                    if (player.isOnline() && !isPlayerVanished(player)) {
                        spawnPoofAt(arrLoc);
                    }
                }, 1L);
            }
        }

        lastTeleportMs.put(player.getUniqueId(), System.currentTimeMillis());
        if (!oneTimeBack) {
            return;
        }
        if (cause != PlayerTeleportEvent.TeleportCause.COMMAND
                && cause != PlayerTeleportEvent.TeleportCause.PLUGIN) {
            return;
        }
        if (to == null) {
            return;
        }
        if (from.getWorld() != null && from.getWorld() == to.getWorld()
                && from.distanceSquared(to) < 25.0) {
            return;
        }

        UUID uuid = player.getUniqueId();
        Long suppressUntil = suppressBackArmUntil.get(uuid);
        if (suppressUntil != null && System.currentTimeMillis() <= suppressUntil) {
            suppressBackArmUntil.remove(uuid);
            backAllowed.remove(uuid);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (player.isOnline()) {
                    clearCmiBackLocation(player);
                }
            }, 1L);
            return;
        }
        suppressBackArmUntil.remove(uuid);
        backAllowed.add(uuid);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        pending.remove(uuid);
        backAllowed.remove(uuid);
        suppressBackArmUntil.remove(uuid);
        lastTeleportMs.remove(uuid);
        tpRequests.remove(uuid);
        for (List<TpRequest> l : tpRequests.values()) {
            l.removeIf(r -> r.requester().equals(uuid));
        }
    }

    @EventHandler
    public void onCommandSend(PlayerCommandSendEvent event) {
        event.getCommands().removeIf(cmd -> cmd.toLowerCase(Locale.ROOT).startsWith("rankhomecost:"));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("rankhomecost.admin") && !sender.isOp()) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to reload RankHomeCost.");
                return true;
            }
            loadSettings();
            pending.clear();
            sender.sendMessage(ChatColor.GREEN + "RankHomeCost configuration reloaded (" + rankCosts.size() + " ranks).");
            return true;
        }

        sender.sendMessage(ChatColor.GOLD + "=== /home Teleport Cost by Rank ===");
        List<Map.Entry<String, Double>> entries = new ArrayList<>(rankCosts.entrySet());
        Collections.reverse(entries);
        for (Map.Entry<String, Double> e : entries) {
            sender.sendMessage(ChatColor.GRAY + " • " + ChatColor.WHITE + capitalize(e.getKey())
                    + ChatColor.GRAY + ": " + ChatColor.YELLOW + MONEY_FMT.format(e.getValue()) + currencySymbol);
        }
        if (claimHomeDiscountEnabled && claimHomeDiscountPercent > 0.0) {
            sender.sendMessage(ChatColor.GREEN + "Landowner perk: " + ChatColor.GRAY + "Homes inside your own paid-up claim get "
                    + ChatColor.YELLOW + formatDiscountPct() + "% off" + ChatColor.GRAY + " /home.");
        }
        if (crossDimEnabled) {
            double otherM = crossDimEnvMultipliers.getOrDefault(org.bukkit.World.Environment.NORMAL, 2.0);
            sender.sendMessage(ChatColor.LIGHT_PURPLE + "Cross-dimension /home: " + ChatColor.YELLOW
                    + formatMultiplier(otherM) + ChatColor.GRAY
                    + " when your /home is in a different dimension/world (Lobby exempt).");
        }
        if (tpCostEnabled) {
            sender.sendMessage(ChatColor.GRAY + "Player teleports (/tpa, /tpahere) cost the same base fee — paid by the requester when accepted.");
        }
        if (sender instanceof Player player) {
            if (isBypassed(player)) {
                sender.sendMessage(ChatColor.GREEN + "Your current /home cost: FREE (on-duty staff bypass)");
            } else {
                Object cmiUser = getCmiUser(player);
                RankCostResult res = resolveCost(player, cmiUser);
                Location homeLoc = resolveHomeLocation(getCmiHomes(cmiUser), "");
                double dimMult = resolveCrossDimensionMultiplier(player, homeLoc);
                double scaled = Math.round(res.cost() * dimMult * 100.0) / 100.0;
                boolean discounted = qualifiesForClaimHomeDiscount(player, homeLoc);
                double finalCost = discounted ? applyClaimDiscount(scaled) : scaled;
                String modifierTag = buildHomeModifierTag(dimMult, player.getWorld(), discounted);
                sender.sendMessage(ChatColor.AQUA + "Your current /home cost (" + res.rankLabel() + "): "
                        + ChatColor.YELLOW + MONEY_FMT.format(finalCost) + currencySymbol
                        + (modifierTag.isEmpty() ? "" : (dimMult > 1.001 ? ChatColor.LIGHT_PURPLE : ChatColor.GREEN) + modifierTag));
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && (sender.hasPermission("rankhomecost.admin") || sender.isOp())) {
            if ("reload".startsWith(args[0].toLowerCase(Locale.ROOT))) {
                return List.of("reload");
            }
        }
        return List.of();
    }

    private boolean recordActivityReport(
        UUID playerUuid, String playerName, String source, String action,
        String actorName, String itemName, int quantity, double amountDelta,
        double grossAmount, double taxAmount, String details
    ) {
        try {
            org.bukkit.plugin.Plugin p = Bukkit.getPluginManager().getPlugin("GrandLandReports");
            if (p == null || !p.isEnabled()) return false;
            java.lang.reflect.Method m = p.getClass().getMethod(
                "record",
                UUID.class, String.class, String.class, String.class,
                String.class, String.class, int.class, double.class,
                double.class, double.class, String.class
            );
            Object res = m.invoke(null, playerUuid, playerName, source, action,
                actorName, itemName, quantity, amountDelta, grossAmount, taxAmount, details);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
