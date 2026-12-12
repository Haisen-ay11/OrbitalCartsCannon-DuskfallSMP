package dev.custom.cartstrike;

import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

public final class CartStrikePlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final String PREFIX = ChatColor.DARK_RED + "[CartStrike] " + ChatColor.GRAY;
    private static final int AIM_RANGE = 120;
    private static final Map<String, String> RODS = new LinkedHashMap<>();
    static {
        RODS.put("rain", "Minecart Rain");
        RODS.put("stab", "Minecart Stab");
        RODS.put("cluster", "Clusterfall");
        RODS.put("railstorm", "Railstorm");
        RODS.put("spiral", "Spiral Drill");
        RODS.put("wall", "Cart Wall");
        RODS.put("lance", "Meteor Lance");
    }
    private final Set<UUID> pending = new HashSet<>();
    private final Map<UUID, Long> lastUse = new HashMap<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("cartstrike")).setExecutor(this);
        Objects.requireNonNull(getCommand("cartstrike")).setTabCompleter(this);
        getLogger().info("CartStrike enabled. Seven minecart abilities loaded.");
    }

    private ItemStack makeRod(String type) {
        ItemStack item = new ItemStack(Material.FISHING_ROD);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.GOLD + "☄ " + RODS.get(type));
        meta.setLore(Arrays.asList(ChatColor.GRAY + "CartStrike ability: " + type,
                ChatColor.YELLOW + "Aim crosshair and right-click or cast/reel to strike.",
                ChatColor.DARK_GRAY + "Custom CartStrike rod"));
        item.setItemMeta(meta);
        return item;
    }

    private String typeOf(ItemStack item) {
        if (item == null || item.getType() != Material.FISHING_ROD || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasLore() || meta.getLore() == null) return null;
        for (String type : RODS.keySet()) {
            if (meta.getLore().contains(ChatColor.GRAY + "CartStrike ability: " + type)) return type;
        }
        return null;
    }

    private void breakRod(Player player, ItemStack usedItem) {
        if (usedItem != null && typeOf(usedItem) != null) {
            usedItem.setAmount(0);
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.0f, 1.0f);
            return;
        }
        ItemStack main = player.getInventory().getItemInMainHand();
        if (typeOf(main) != null) {
            player.getInventory().setItemInMainHand(null);
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.0f, 1.0f);
            return;
        }
        ItemStack off = player.getInventory().getItemInOffHand();
        if (typeOf(off) != null) {
            player.getInventory().setItemInOffHand(null);
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.0f, 1.0f);
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(PREFIX + "/cartstrike give <player> <rain|stab|cluster|railstorm|spiral|wall|lance>");
            sender.sendMessage(PREFIX + "Use /cartstrike give <player> all to receive every rod.");
            return true;
        }
        if (args[0].equalsIgnoreCase("give")) {
            if (!sender.hasPermission("cartstrike.give")) {
                sender.sendMessage(PREFIX + ChatColor.RED + "No permission.");
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage(PREFIX + "Usage: /cartstrike give <player> <type|all>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(PREFIX + "Player must be online.");
                return true;
            }
            if (args[2].equalsIgnoreCase("all")) {
                for (String type : RODS.keySet()) target.getInventory().addItem(makeRod(type));
            } else {
                String type = args[2].toLowerCase(Locale.ROOT);
                if (!RODS.containsKey(type)) {
                    sender.sendMessage(PREFIX + "Unknown ability. Options: " + String.join(", ", RODS.keySet()));
                    return true;
                }
                target.getInventory().addItem(makeRod(type));
            }
            sender.sendMessage(PREFIX + "Issued CartStrike rod(s) to " + target.getName() + ".");
            target.sendMessage(PREFIX + "You received CartStrike rod(s).");
            return true;
        }
        sender.sendMessage(PREFIX + "Use /cartstrike give <player> <type|all>.");
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender s, Command c, String a, String[] args) {
        if (args.length == 1) return Collections.singletonList("give");
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) return null;
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            List<String> out = new ArrayList<>(RODS.keySet());
            out.add("all");
            return out;
        }
        return Collections.emptyList();
    }

    @EventHandler(ignoreCancelled = true) public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        String type = typeOf(item);
        if (type == null) return;
        Player player = event.getPlayer();
        if (pending.contains(player.getUniqueId())) return;
        Location targetLoc = crosshairTarget(player, AIM_RANGE);
        if (targetLoc != null) {
            event.setCancelled(true);
            if (launchPattern(player, targetLoc, type)) {
                breakRod(player, item);
            }
        }
    }

    @EventHandler(ignoreCancelled = true) public void onFish(PlayerFishEvent event) {
        Player player = event.getPlayer();
        ItemStack main = player.getInventory().getItemInMainHand();
        ItemStack off = player.getInventory().getItemInOffHand();
        ItemStack usedRod = typeOf(main) != null ? main : (typeOf(off) != null ? off : null);
        String type = typeOf(usedRod);
        if (type == null) return;
        PlayerFishEvent.State state = event.getState();
        if (state == PlayerFishEvent.State.FISHING) {
            pending.add(player.getUniqueId());
            return;
        }
        if (!pending.remove(player.getUniqueId())) return;
        if (state != PlayerFishEvent.State.IN_GROUND
                && state != PlayerFishEvent.State.CAUGHT_ENTITY
                && state != PlayerFishEvent.State.CAUGHT_FISH
                && state != PlayerFishEvent.State.REEL_IN) return;
        event.setExpToDrop(0);
        Location aimLoc = crosshairTarget(player, AIM_RANGE);
        Location hit = aimLoc != null
                ? aimLoc
                : event.getHook().getLocation().getBlock().getLocation().add(0.5, 1, 0.5);
        if (launchPattern(player, hit, type)) {
            breakRod(player, usedRod);
            if (event.getHook() != null) {
                event.getHook().remove();
            }
        }
    }

    private Location crosshairTarget(Player player, int range) {
        try {
            RayTraceResult blockHit = player.rayTraceBlocks(range, FluidCollisionMode.NEVER);
            if (blockHit != null && blockHit.getHitPosition() != null) {
                return blockHit.getHitPosition().toLocation(player.getWorld()).add(0, 0.5, 0);
            }
        } catch (Throwable ignored) { }
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        for (double dist = 2.0; dist <= range; dist += 1.0) {
            Location check = eye.clone().add(dir.clone().multiply(dist));
            if (!check.getBlock().isPassable()) {
                return check.add(0, 0.5, 0);
            }
        }
        return null;
    }

    private boolean launchPattern(Player owner, Location center, String type) {
        long now = System.currentTimeMillis();
        long previous = lastUse.getOrDefault(owner.getUniqueId(), 0L);
        if (now - previous < 1800) return false;
        lastUse.put(owner.getUniqueId(), now);
        World world = center.getWorld();
        if (world == null) return false;
        switch (type) {
            case "rain" -> spawnRings(center, 36.0, 9, 12, 20.0, 1.0f);
            case "stab" -> spawnRings(center, 12.0, 4, 8, 18.0, 2.2f);
            case "cluster" -> {
                for (int i = 0; i < 4; i++) {
                    final int ringWave = i;
                    getServer().getScheduler().runTaskLater(
                            this,
                            () -> spawnRings(center, 14.0 + (ringWave * 6.0), 3, 10, 20.0 + (ringWave * 2.0), 1.4f),
                            i * 5L
                    );
                }
            }
            case "railstorm" -> spawnRings(center, 32.0, 7, 14, 22.0, 1.5f);
            case "spiral" -> {
                for (int i = 0; i < 12; i++) {
                    final int step = i;
                    getServer().getScheduler().runTaskLater(this, () -> {
                        double radius = 3.0 + (step * 2.6);
                        int count = 12 + (step * 3);
                        spawnSingleRing(center, radius, count, 20.0, 1.1f);
                    }, i * 2L);
                }
            }
            case "wall" -> spawnRings(center, 28.0, 6, 12, 20.0, 1.0f);
            case "lance" -> spawnRings(center, 20.0, 5, 12, 28.0, 3.0f);
            default -> spawnRings(center, 32.0, 8, 10, 20.0, 1.0f);
        }
        return true;
    }

    private void spawnRings(Location center, double maxRadius, int rings, int baseCountPerRing, double heightOffset, float yield) {
        for (int r = 1; r <= rings; r++) {
            double radius = (maxRadius * r) / rings;
            int count = baseCountPerRing * r;
            spawnSingleRing(center, radius, count, heightOffset, yield);
        }
    }

    private void spawnSingleRing(Location center, double radius, int count, double heightOffset, float yield) {
        World world = center.getWorld();
        if (world == null || count <= 0) return;
        for (int i = 0; i < count; i++) {
            double angle = (2.0 * Math.PI * i) / count;
            double x = center.getX() + radius * Math.cos(angle);
            double z = center.getZ() + radius * Math.sin(angle);
            Location spawn = new Location(world, x, center.getY() + heightOffset, z);
            ExplosiveMinecart cart = (ExplosiveMinecart) world.spawnEntity(spawn, EntityType.MINECART_TNT);
            cart.setVelocity(new Vector(0, -0.25, 0));
            cart.setFuseTicks(10000);
            watchLanding(cart, yield);
        }
    }

    private void watchLanding(ExplosiveMinecart cart, float yield) {
        final int[] ticks = {0};
        final org.bukkit.scheduler.BukkitTask[] task = new org.bukkit.scheduler.BukkitTask[1];
        task[0] = getServer().getScheduler().runTaskTimer(this, () -> {
            if (!cart.isValid() || cart.isDead()) {
                task[0].cancel();
                return;
            }
            ticks[0]++;
            if (cart.isOnGround() || ticks[0] >= 160) {
                Location at = cart.getLocation();
                World w = at.getWorld();
                if (w != null) w.createExplosion(at, yield, false, true, cart);
                cart.remove();
                task[0].cancel();
            }
        }, 1L, 1L);
    }
}
