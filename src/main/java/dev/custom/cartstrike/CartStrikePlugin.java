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
import org.bukkit.util.Vector;

public final class CartStrikePlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final String PREFIX = ChatColor.DARK_RED + "[CartStrike] " + ChatColor.GRAY;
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
                ChatColor.YELLOW + (type.equals("stab") ? "Right-click to strike." : "Cast, then reel in to strike."),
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
        String type = typeOf(event.getItem());
        if (type == null) return;
        Player player = event.getPlayer();
        if (type.equals("stab")) {
            event.setCancelled(true);
            Location target = target(player, 45);
            if (target != null) launchPattern(player, target, type);
        }
    }

    @EventHandler(ignoreCancelled = true) public void onFish(PlayerFishEvent event) {
        Player player = event.getPlayer();
        String type = typeOf(player.getInventory().getItemInMainHand());
        if (type == null) type = typeOf(player.getInventory().getItemInOffHand());
        if (type == null || type.equals("stab")) return;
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
        Location hit = event.getHook().getLocation().getBlock().getLocation().add(0.5, 1, 0.5);
        launchPattern(player, hit, type);
    }

    private Location target(Player p, int range) {
        try {
            var result = p.rayTraceBlocks(range);
            if (result != null && result.getHitBlock() != null) {
                return result.getHitBlock().getLocation().add(0.5, 1, 0.5);
            }
        } catch (Throwable ignored) { }
        return p.getTargetBlockExact(range) == null ? null : p.getTargetBlockExact(range).getLocation().add(0.5, 1, 0.5);
    }

    private void launchPattern(Player owner, Location center, String type) {
        long now = System.currentTimeMillis();
        long previous = lastUse.getOrDefault(owner.getUniqueId(), 0L);
        if (now - previous < 1800) return;
        lastUse.put(owner.getUniqueId(), now);
        World world = center.getWorld();
        if (world == null) return;
        owner.sendMessage(PREFIX + ChatColor.RED + RODS.get(type) + ChatColor.GRAY + " incoming!");
        Random random = new Random();
        switch (type) {
            case "rain" -> drop(owner, center, 18, 8, 1.0f);
            case "stab" -> drop(owner, center, 9, 3, 2.2f);
            case "cluster" -> {
                for (int i = 0; i < 5; i++) {
                    getServer().getScheduler().runTaskLater(
                            this,
                            () -> drop(owner, center.clone().add(random.nextInt(9) - 4, 0, random.nextInt(9) - 4), 5, 5, 1.4f),
                            i * 5L
                    );
                }
            }
            case "railstorm" -> {
                for (int i = 0; i < 13; i++) {
                    Location point = center.clone().add((i - 6) * 1.6, 0, 0);
                    drop(owner, point, 1, 15, 1.5f);
                }
            }
            case "spiral" -> {
                for (int i = 0; i < 16; i++) {
                    final int step = i;
                    getServer().getScheduler().runTaskLater(this, () -> {
                        double angle = step * Math.PI / 4.0;
                        Location point = center.clone().add(Math.cos(angle) * 2.5, 0, Math.sin(angle) * 2.5);
                        drop(owner, point, 2, 9, 1.1f);
                    }, i * 2L);
                }
            }
            case "wall" -> {
                for (int x = -4; x <= 4; x++) {
                    for (int y = 0; y < 3; y++) {
                        drop(owner, center.clone().add(x * 1.5, y * 2, 0), 1, 12, 1.0f);
                    }
                }
            }
            case "lance" -> drop(owner, center, 1, 28, 3.0f);
            default -> drop(owner, center, 10, 8, 1.0f);
        }
    }

    private void drop(Player owner, Location center, int count, int radius, float yield) {
        World world = center.getWorld();
        if (world == null) return;
        Random r = new Random();
        for (int i = 0; i < count; i++) {
            Location spawn = center.clone().add(
                    (r.nextDouble() * 2 - 1) * radius,
                    18 + r.nextInt(9),
                    (r.nextDouble() * 2 - 1) * radius
            );
            ExplosiveMinecart cart = (ExplosiveMinecart) world.spawnEntity(spawn, EntityType.MINECART_TNT);
            cart.setVelocity(new Vector(
                    (center.getX() - spawn.getX()) * 0.025,
                    -0.15,
                    (center.getZ() - spawn.getZ()) * 0.025
            ));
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
