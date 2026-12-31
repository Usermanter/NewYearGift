package io.github.tabbit.newyeargift;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NewYearGift —— 跨年礼包插件（Paper 1.21.11）。
 *
 * 玩家输入 /跨年礼包 即可领取：重锤 x1、鞘翅 x1、钻石 x50、金币 x999（Vault），
 * 同时听到末影龙被击败的音效和经验球吸取的音效，并收到一句「新年快乐！！！」。
 * 只有领取者本人能看到提示、听到音效，不做任何全服播报。
 */
public final class NewYearGiftPlugin extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    /** 允许使用礼包命令的权限（默认所有人）。 */
    public static final String PERM_USE = "newyeargift.use";
    /** 管理员权限：重置领取记录 / 重载配置。 */
    public static final String PERM_ADMIN = "newyeargift.admin";

    /**
     * 中文命令标签。Bukkit 的 plugin.yml 命令名只允许 [a-zA-Z0-9_-]，
     * 所以中文命令名通过「别名 + 命令预处理兜底」两条路实现：
     * 1) plugin.yml 里把「跨年礼包」注册为 newyeargift 的别名；
     * 2) 监听 PlayerCommandPreprocessEvent，即使别名没注册成功也能命中。
     */
    private static final List<String> CN_LABELS = List.of("跨年礼包", "新年礼包");

    private Economy economy;
    private File dataFile;
    /** 玩家 UUID -> 上次领取时间（毫秒）。存在即表示领取过。 */
    private final Map<UUID, Long> claimedAt = new HashMap<>();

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

        getLogger().info("跨年礼包插件已启用。经济服务: "
                + (economy != null ? economy.getName() : "未找到 Vault 经济服务（金币将无法发放）"));
    }

    @Override
    public void onDisable() {
        saveData();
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
        if (!sender.hasPermission(PERM_ADMIN)) {
            return out;
        }
        if (args.length == 1) {
            for (String sub : List.of("reload", "reset")) {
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
                claimedAt.remove(target.getUniqueId());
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
    // 领取逻辑
    // ------------------------------------------------------------------

    private void claim(Player player) {
        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();
        boolean oneTime = getConfig().getBoolean("one-time", true);
        long cooldownMillis = Math.max(0L, getConfig().getLong("cooldown-seconds", 0L)) * 1000L;
        Long last = claimedAt.get(uuid);

        if (last != null) {
            if (oneTime) {
                message(player, "already");
                return;
            }
            if (cooldownMillis > 0 && now - last < cooldownMillis) {
                long remainSeconds = (cooldownMillis - (now - last) + 999L) / 1000L;
                message(player, "cooldown", "%seconds%", Long.toString(remainSeconds));
                return;
            }
        }

        // 1) 物品：重锤、鞘翅、钻石（背包满了就掉落在脚下）
        int maceAmount = Math.max(0, getConfig().getInt("gift.mace-amount", 1));
        int elytraAmount = Math.max(0, getConfig().getInt("gift.elytra-amount", 1));
        int diamondAmount = Math.max(0, getConfig().getInt("gift.diamond-amount", 50));

        List<ItemStack> items = new ArrayList<>();
        if (maceAmount > 0) {
            items.add(new ItemStack(Material.MACE, maceAmount));
        }
        if (elytraAmount > 0) {
            items.add(new ItemStack(Material.ELYTRA, elytraAmount));
        }
        if (diamondAmount > 0) {
            items.add(new ItemStack(Material.DIAMOND, diamondAmount));
        }
        if (!items.isEmpty()) {
            Map<Integer, ItemStack> leftover = player.getInventory().addItem(items.toArray(new ItemStack[0]));
            if (!leftover.isEmpty()) {
                Location dropAt = player.getLocation();
                for (ItemStack stack : leftover.values()) {
                    player.getWorld().dropItemNaturally(dropAt, stack);
                }
            }
        }

        // 2) 金币（Vault）
        double coins = getConfig().getDouble("gift.coins", 999D);
        if (coins > 0) {
            if (economy == null) {
                resolveEconomy();
            }
            if (economy == null) {
                message(player, "economy-missing");
            } else {
                EconomyResponse response = economy.depositPlayer(player, coins);
                if (!response.transactionSuccess()) {
                    message(player, "economy-failed", "%error%", String.valueOf(response.errorMessage));
                }
            }
        }

        // 3) 记录领取时间
        claimedAt.put(uuid, now);
        saveData();

        // 4) 领取音效：末影龙被击败 + 经验球吸取（只放给本人）
        playClaimSounds(player);

        // 5) 新年祝福（只发给领取者本人，不做全服播报）
        message(player, "claimed",
                "%player%", player.getName(),
                "%mace%", Integer.toString(maceAmount),
                "%elytra%", Integer.toString(elytraAmount),
                "%diamond%", Integer.toString(diamondAmount),
                "%coins%", coins == Math.rint(coins) ? Long.toString((long) coins) : Double.toString(coins));
    }

    // ------------------------------------------------------------------
    // 音效
    // ------------------------------------------------------------------

    /**
     * 给领取者播放音效：末影龙被击败的声音 + 经验球吸取的声音。
     * 只对本人播放（playSound 只发给该玩家），其它玩家听不到。
     */
    private void playClaimSounds(Player player) {
        if (!getConfig().getBoolean("sounds.enabled", true)) {
            return;
        }
        float volume = (float) getConfig().getDouble("sounds.volume", 1.0D);
        float pitch = (float) getConfig().getDouble("sounds.pitch", 1.0D);
        Location at = player.getLocation();

        if (getConfig().getBoolean("sounds.ender-dragon-death", true)) {
            player.playSound(at, Sound.ENTITY_ENDER_DRAGON_DEATH, volume, pitch);
        }
        if (getConfig().getBoolean("sounds.experience-pickup", true)) {
            player.playSound(at, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, volume, pitch);
        }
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

    /** 匹配任何没被替换掉的占位符，例如 %player%、%mace%。 */
    private static final Pattern UNRESOLVED = Pattern.compile("%[A-Za-z_][A-Za-z0-9_]*%");

    private String rawMessage(String key, String... placeholders) {
        String prefix = color(getConfig().getString("messages.prefix", ""));
        String body = getConfig().getString("messages." + key, "");
        String text = prefix + body;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            text = replaceToken(text, placeholders[i], placeholders[i + 1]);
        }
        // 兜底：如果配置里还残留没替换掉的占位符（比如 config.yml 与插件版本不配套），
        // 就直接用内置文案，绝不让玩家看到 %player%、%mace% 这种原始符号。
        if (UNRESOLVED.matcher(text).find() && "claimed".equals(key)) {
            text = builtinClaimed(placeholders);
        }
        return color(text);
    }

    /** 不区分大小写地把 %xxx% 替换为真实数值。 */
    private static String replaceToken(String text, String token, String value) {
        return Pattern.compile(Pattern.quote(token), Pattern.CASE_INSENSITIVE)
                .matcher(text)
                .replaceAll(Matcher.quoteReplacement(value));
    }

    /** 内置的领取成功文案，用于配置占位符异常时的兜底。 */
    private String builtinClaimed(String... placeholders) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            values.put(placeholders[i].toLowerCase(Locale.ROOT), placeholders[i + 1]);
        }
        return color(getConfig().getString("messages.prefix", "&6&l[跨年礼包] &r"))
                + color("&a新年快乐！！！&7 恭喜 &e" + values.getOrDefault("%player%", "玩家")
                + "&7 领取了跨年礼包：&b重锤 x" + values.getOrDefault("%mace%", "1")
                + " &7+ &b鞘翅 x" + values.getOrDefault("%elytra%", "1")
                + " &7+ &b钻石 x" + values.getOrDefault("%diamond%", "50")
                + " &7+ &e金币 x" + values.getOrDefault("%coins%", "999"));
    }

    private static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    private void loadData() {
        claimedAt.clear();
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection section = yaml.getConfigurationSection("claimed");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            try {
                claimedAt.put(UUID.fromString(key), section.getLong(key, 0L));
            } catch (IllegalArgumentException ignored) {
                getLogger().warning("data.yml 中存在无效的 UUID 记录: " + key);
            }
        }
    }

    private void saveData() {
        if (dataFile == null) {
            dataFile = new File(getDataFolder(), "data.yml");
        }
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().warning("无法创建插件数据目录，领取记录将不会被保存。");
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Long> entry : claimedAt.entrySet()) {
            yaml.set("claimed." + entry.getKey(), entry.getValue());
        }
        try {
            yaml.save(dataFile);
        } catch (IOException exception) {
            getLogger().warning("保存 data.yml 失败: " + exception.getMessage());
        }
    }
}
