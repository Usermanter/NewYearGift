package io.github.tabbit.newyeargift;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * NewYearGift —— 跨年礼包（7 天签到）插件，Paper 1.21.11。
 *
 * 玩家每天输入一次 /跨年礼包 领当天的奖励，共 7 天，奖励价值逐天递增：
 * 前几天是钻石 + 金币，第 6 天加鞘翅，第 7 天（最后一天）是重锤 + 鞘翅 + 钻石 + 金币。
 * 每天只能领一次（按 config.yml 里的时区和刷新时间判断“今天”），领满 7 天就结束。
 * 奖励与音效只发给领取者本人，不做任何全服播报。
 */
public final class NewYearGiftPlugin extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    /** 允许使用礼包命令的权限（默认所有人）。 */
    public static final String PERM_USE = "newyeargift.use";
    /** 管理员权限：重置签到进度 / 重载配置。 */
    public static final String PERM_ADMIN = "newyeargift.admin";

    /**
     * 中文命令标签。Bukkit 的 plugin.yml 命令名只允许 [a-zA-Z0-9_-]，
     * 所以中文命令名通过「别名 + 命令预处理兜底」两条路实现：
     * 1) plugin.yml 里把「跨年礼包」注册为 newyeargift 的别名；
     * 2) 监听 PlayerCommandPreprocessEvent，即使别名没注册成功也能命中。
     */
    private static final List<String> CN_LABELS = List.of("跨年礼包", "新年礼包");

    /** 常见物品的中文显示名，没收录的就退回英文 ID。 */
    private static final Map<String, String> CN_NAMES = Map.ofEntries(
            Map.entry("MACE", "重锤"),
            Map.entry("ELYTRA", "鞘翅"),
            Map.entry("DIAMOND", "钻石"),
            Map.entry("EMERALD", "绿宝石"),
            Map.entry("NETHERITE_INGOT", "下界合金锭"),
            Map.entry("GOLD_INGOT", "金锭"),
            Map.entry("IRON_INGOT", "铁锭"),
            Map.entry("EXPERIENCE_BOTTLE", "附魔之瓶"),
            Map.entry("ENCHANTED_GOLDEN_APPLE", "附魔金苹果"),
            Map.entry("TOTEM_OF_UNDYING", "不死图腾"),
            Map.entry("NETHER_STAR", "下界之星")
    );

    private Economy economy;
    private File dataFile;
    private final Map<UUID, Progress> progress = new HashMap<>();

    /** 每名玩家的签到进度。 */
    private static final class Progress {
        int day;            // 已经签到到第几天（0 = 还没签过）
        String lastDate = ""; // 最近一次签到的“签到日”键（yyyy-MM-dd，已扣除刷新时间）
    }

    /** 一天的签到奖励（已解析成 ItemStack 和描述文本）。 */
    private record Reward(List<ItemStack> items, double coins, String description) {
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadData();
        resolveEconomy();

        PluginCommand command = getCommand("newyeargift");
        if (command != null) {
            command.setExecutor(this);
            command.setTabCompleter(this);
        }
        getServer().getPluginManager().registerEvents(this, this);

        getLogger().info("跨年礼包（7 天签到）插件已启用。经济服务: "
                + (economy != null ? economy.getName() : "未找到 Vault 经济服务（金币将无法发放）"));
    }

    @Override
    public void onDisable() {
        saveData();
    }

    // ------------------------------------------------------------------
    // 时间：用配置的时区 + 刷新时间算出“今天”
    // ------------------------------------------------------------------

    private String todayKey() {
        ZoneId zone;
        try {
            zone = ZoneId.of(getConfig().getString("checkin.timezone", "Asia/Shanghai"));
        } catch (RuntimeException exception) {
            zone = ZoneId.systemDefault();
        }
        int resetHour = Math.max(0, Math.min(23, getConfig().getInt("checkin.reset-hour", 0)));
        return LocalDateTime.now(zone).minusHours(resetHour).toLocalDate().toString();
    }

    private int totalDays() {
        return Math.max(1, getConfig().getInt("checkin.days", 7));
    }

    // ------------------------------------------------------------------
    // 经济（Vault）
    // ------------------------------------------------------------------

    private void resolveEconomy() {
        economy = null;
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            return;
        }
        RegisteredServiceProvider<Economy> registration =
                getServer().getServicesManager().getRegistration(Economy.class);
        if (registration != null) {
            economy = registration.getProvider();
        }
    }

    // ------------------------------------------------------------------
    // 命令
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        handle(sender, args);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1 && args[0].isEmpty()) {
            out.add("status");
        }
        if (!sender.hasPermission(PERM_ADMIN)) {
            return out;
        }
        if (args.length == 1) {
            for (String sub : List.of("status", "reload", "reset")) {
                if (sub.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    out.add(sub);
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (online.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    out.add(online.getName());
                }
            }
        }
        return out;
    }

    /**
     * 中文命令名的兜底入口：玩家输入 /跨年礼包 时，即使 plugin.yml 别名被服务端拒绝，
     * 这里也会拦截并执行同样逻辑（取消原命令，避免重复处理）。
     */
    @EventHandler(ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        if (!raw.startsWith("/")) {
            return;
        }
        String[] parts = raw.substring(1).split("\\s+", 2);
        String used = parts[0];
        boolean match = false;
        for (String label : CN_LABELS) {
            if (label.equalsIgnoreCase(used)) {
                match = true;
                break;
            }
        }
        if (!match) {
            return;
        }
        event.setCancelled(true);
        String[] args = parts.length > 1 && !parts[1].isBlank() ? parts[1].trim().split("\\s+") : new String[0];
        handle(event.getPlayer(), args);
    }

    private void handle(CommandSender sender, String[] args) {
        if (args.length > 0) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("status")) {
                if (sender instanceof Player player) {
                    showStatus(player);
                } else {
                    message(sender, "player-only");
                }
                return;
            }
            if (sub.equals("reload")) {
                if (!sender.hasPermission(PERM_ADMIN)) {
                    message(sender, "no-permission");
                    return;
                }
                reloadConfig();
                resolveEconomy();
                message(sender, "reloaded");
                return;
            }
            if (sub.equals("reset")) {
                if (!sender.hasPermission(PERM_ADMIN)) {
                    message(sender, "no-permission");
                    return;
                }
                if (args.length < 2) {
                    message(sender, "usage");
                    return;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    message(sender, "player-not-found", "%player%", args[1]);
                    return;
                }
                progress.remove(target.getUniqueId());
                saveData();
                message(sender, "reset", "%player%", target.getName());
                return;
            }
            // 未知子命令：提示用法，避免误以为在领礼包
            message(sender, "usage");
            return;
        }

        if (!(sender instanceof Player player)) {
            message(sender, "player-only");
            return;
        }
        if (!player.hasPermission(PERM_USE)) {
            message(player, "no-permission");
            return;
        }
        claim(player);
    }

    // ------------------------------------------------------------------
    // 签到逻辑
    // ------------------------------------------------------------------

    private void claim(Player player) {
        int total = totalDays();
        Progress state = progress.computeIfAbsent(player.getUniqueId(), key -> new Progress());
        String today = todayKey();

        // 今天已经签过到（或者进度已满）
        if (state.day >= total) {
            message(player, "finished", "%total%", Integer.toString(total));
            return;
        }
        if (today.equals(state.lastDate)) {
            message(player, "already",
                    "%day%", Integer.toString(state.day),
                    "%total%", Integer.toString(total));
            return;
        }

        // 断签处理：隔了一天以上没来，按配置决定是否清零重来
        if (state.day > 0 && !state.lastDate.isEmpty() && getConfig().getBoolean("checkin.reset-on-miss", false)) {
            try {
                if (LocalDate.parse(state.lastDate).isBefore(LocalDate.parse(today).minusDays(1))) {
                    state.day = 0;
                }
            } catch (RuntimeException ignored) {
                state.day = 0;
            }
        }

        int nextDay = state.day + 1;
        Reward reward = readReward(nextDay);

        // 1) 发物品（背包满了掉在脚下，不会丢）
        if (!reward.items().isEmpty()) {
            Map<Integer, ItemStack> leftover =
                    player.getInventory().addItem(reward.items().toArray(new ItemStack[0]));
            if (!leftover.isEmpty()) {
                Location dropAt = player.getLocation();
                for (ItemStack stack : leftover.values()) {
                    player.getWorld().dropItemNaturally(dropAt, stack);
                }
            }
        }

        // 2) 发金币（Vault）
        if (reward.coins() > 0) {
            if (economy == null) {
                resolveEconomy();
            }
            if (economy == null) {
                message(player, "economy-missing");
            } else {
                EconomyResponse response = economy.depositPlayer(player, reward.coins());
                if (!response.transactionSuccess()) {
                    message(player, "economy-failed", "%error%", String.valueOf(response.errorMessage));
                }
            }
        }

        // 3) 记录进度
        state.day = nextDay;
        state.lastDate = today;
        saveData();

        // 4) 音效：平时放经验球吸取，最后一天放末影龙被击败（再补一次经验球吸取），只给本人听
        if (nextDay >= total) {
            playSound(player, "sounds.final");
            playSound(player, "sounds.bonus");
        } else {
            playSound(player, "sounds.daily");
        }

        // 5) 提示（只发给本人）
        message(player, "claimed",
                "%day%", Integer.toString(nextDay),
                "%total%", Integer.toString(total),
                "%rewards%", reward.description());
        if (nextDay >= total) {
            message(player, "finished", "%total%", Integer.toString(total));
        }
    }

    private void showStatus(Player player) {
        int total = totalDays();
        Progress state = progress.get(player.getUniqueId());
        int day = state == null ? 0 : state.day;
        if (day >= total) {
            message(player, "status-finished", "%total%", Integer.toString(total));
            return;
        }
        String next = readReward(day + 1).description();
        String key = day == 0 ? "status-none" : "status";
        message(player, key,
                "%day%", Integer.toString(day),
                "%total%", Integer.toString(total),
                "%next%", next);
    }

    // ------------------------------------------------------------------
    // 奖励解析
    // ------------------------------------------------------------------

    private Reward readReward(int day) {
        String base = "rewards." + day;
        List<ItemStack> items = new ArrayList<>();
        StringBuilder description = new StringBuilder();
        double coins = getConfig().getDouble(base + ".coins", 0D);

        ConfigurationSection itemSection = getConfig().getConfigurationSection(base + ".items");
        if (itemSection != null) {
            for (String key : itemSection.getKeys(false)) {
                Material material = Material.matchMaterial(key);
                int amount = itemSection.getInt(key, 0);
                if (material == null || !material.isItem() || amount <= 0) {
                    getLogger().warning("第 " + day + " 天的奖励里有无效物品: " + key + " x" + amount + "，已跳过");
                    continue;
                }
                items.add(new ItemStack(material, amount));
                appendPart(description, "&b" + displayName(material) + " &7x" + amount);
            }
        }
        if (coins > 0) {
            appendPart(description, "&e金币 &7x" + formatNumber(coins));
        }
        if (description.length() == 0) {
            description.append("&7(空)");
        }
        return new Reward(items, coins, description.toString());
    }

    private static void appendPart(StringBuilder builder, String part) {
        if (builder.length() > 0) {
            builder.append("&7 + ");
        }
        builder.append(part);
    }

    private static String displayName(Material material) {
        String cn = CN_NAMES.get(material.name());
        return cn != null ? cn : material.name().toLowerCase(Locale.ROOT);
    }

    private static String formatNumber(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    // ------------------------------------------------------------------
    // 音效
    // ------------------------------------------------------------------

    private void playSound(Player player, String configPath) {
        if (!getConfig().getBoolean("sounds.enabled", true)) {
            return;
        }
        String key = getConfig().getString(configPath, "");
        if (key == null || key.isBlank()) {
            return;
        }
        Sound sound = Registry.SOUNDS.get(NamespacedKey.minecraft(key.trim().toLowerCase(Locale.ROOT)));
        if (sound == null) {
            getLogger().warning("未知音效 ID: " + key + "（配置项 " + configPath + "）");
            return;
        }
        float volume = (float) getConfig().getDouble("sounds.volume", 1.0D);
        float pitch = (float) getConfig().getDouble("sounds.pitch", 1.0D);
        player.playSound(player.getLocation(), sound, volume, pitch);
    }

    // ------------------------------------------------------------------
    // 消息与数据
    // ------------------------------------------------------------------

    /** 读取 messages.<key>，替换占位符并上色。 */
    private void message(CommandSender sender, String key, String... placeholders) {
        String text = rawMessage(key, placeholders);
        if (!text.isEmpty()) {
            sender.sendMessage(text);
        }
    }

    private String rawMessage(String key, String... placeholders) {
        String prefix = color(getConfig().getString("messages.prefix", ""));
        String body = getConfig().getString("messages." + key, "");
        String text = prefix + body;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            text = text.replace(placeholders[i], placeholders[i + 1]);
        }
        return color(text);
    }

    private static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    private void loadData() {
        progress.clear();
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);

        // 新格式：players.<uuid>.day / players.<uuid>.last-date
        ConfigurationSection players = yaml.getConfigurationSection("players");
        if (players != null) {
            for (String key : players.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    Progress state = new Progress();
                    state.day = players.getInt(key + ".day", 0);
                    state.lastDate = players.getString(key + ".last-date", "");
                    progress.put(uuid, state);
                } catch (IllegalArgumentException ignored) {
                    getLogger().warning("data.yml 中存在无效的 UUID 记录: " + key);
                }
            }
        }

        // 旧版（一次性领取）数据迁移：老玩家视为已经签满全部天数
        ConfigurationSection legacy = yaml.getConfigurationSection("claimed");
        if (legacy != null) {
            int total = totalDays();
            for (String key : legacy.getKeys(false)) {
                try {
                    progress.putIfAbsent(UUID.fromString(key), new Progress());
                    Progress state = progress.get(UUID.fromString(key));
                    if (state != null && state.day < total) {
                        state.day = total;
                    }
                } catch (IllegalArgumentException ignored) {
                    // 忽略无效记录
                }
            }
            getLogger().info("已把旧版一次性领取记录迁移为“已签满 7 天”。");
        }
    }

    private void saveData() {
        if (dataFile == null) {
            dataFile = new File(getDataFolder(), "data.yml");
        }
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().warning("无法创建插件数据目录，签到进度将不会被保存。");
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Progress> entry : progress.entrySet()) {
            String base = "players." + entry.getKey();
            yaml.set(base + ".day", entry.getValue().day);
            yaml.set(base + ".last-date", entry.getValue().lastDate);
        }
        try {
            yaml.save(dataFile);
        } catch (IOException exception) {
            getLogger().warning("保存 data.yml 失败: " + exception.getMessage());
        }
    }
}
