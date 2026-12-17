package pl.brutalbox.swieta;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * BrutalGuard — Kompletny Anti-Cheat + Anti-Bot + Panel Kontrolny (/ac, /antibot) + Alerty Administracji na czacie (Paper 26.4).
 */
public final class BrutalBoxGuardManager implements Listener {

    private static final String PANEL_TITLE = "BrutalGuard | Panel Kontrolny";
    private static final String LOGS_TITLE = "BrutalGuard | Ostatnie Alerty";
    private static final List<String> CHECK_IDS = List.of(
            "killaura", "reach", "autoclicker", "fly", "speed", "antikb", "timer", "scaffold"
    );
    private static final Pattern BOT_NAME_PATTERN = Pattern.compile("^(MCBot|BotWave|TestBot|SpamBot|DropBot|Proxy)[_0-9]*$", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final JavaPlugin plugin;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final Set<UUID> mutedAlerts = new HashSet<>();
    private final Map<UUID, Map<String, Integer>> violations = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> clickWindows = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> packetWindows = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> placeWindows = new ConcurrentHashMap<>();
    private final Map<UUID, Long> airStartTimes = new ConcurrentHashMap<>();
    private final Map<UUID, Location> lastSafeLocations = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastDamageTimes = new ConcurrentHashMap<>();
    private final Map<UUID, Location> joinLocations = new ConcurrentHashMap<>();
    private final Set<UUID> verifiedMovePlayers = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> pingedIps = new ConcurrentHashMap<>();
    private final Deque<String> recentAlerts = new ArrayDeque<>();

    private final AtomicInteger joinsInCurrentSecond = new AtomicInteger(0);
    private volatile long currentJoinSecondEpoch = 0L;
    private volatile long autoLockdownUntilMs = 0L;
    private final AtomicInteger blockedBotsTotal = new AtomicInteger(0);

    public BrutalBoxGuardManager(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    private String staffPermission() {
        return cfg().getString("staff-permission", "brutalbox.staff");
    }

    private String prefix() {
        return cfg().getString("alert-prefix", "[BrutalGuard]");
    }

    private boolean hasBypass(Player player) {
        return player.hasPermission("brutalbox.ac.bypass");
    }

    private boolean isCheckEnabled(String id) {
        return cfg().getBoolean("checks." + id + ".enabled", true);
    }

    private double getThreshold(String id, double def) {
        return cfg().getDouble("checks." + id + ".threshold", def);
    }

    private int getMaxVl(String id, int def) {
        return cfg().getInt("checks." + id + ".max-vl", def);
    }

    private String getPunishment(String id) {
        return cfg().getString("checks." + id + ".punishment", "KICK").toUpperCase();
    }

    private boolean shouldCancel(String id) {
        return cfg().getBoolean("checks." + id + ".cancel-event", true);
    }

    private boolean isLockdownActive() {
        return cfg().getBoolean("antibot.manual-lockdown", false)
                || System.currentTimeMillis() < autoLockdownUntilMs;
    }

    public boolean handleAcCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission(staffPermission())) {
            sender.sendMessage(Component.text("Brak uprawnien (" + staffPermission() + ").", NamedTextColor.RED));
            return true;
        }

        if (args.length == 0) {
            if (sender instanceof Player player) {
                openControlPanel(player);
            } else {
                sender.sendMessage("Uzyj /ac alerts | /ac toggle <modul> | /ac check <gracz> | /ac reload");
            }
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "alerts" -> {
                if (!(sender instanceof Player player)) return true;
                if (mutedAlerts.contains(player.getUniqueId())) {
                    mutedAlerts.remove(player.getUniqueId());
                    player.sendMessage(Component.text(prefix() + " Wlaczono alerty cheatow na Twoim czacie.", NamedTextColor.GREEN));
                } else {
                    mutedAlerts.add(player.getUniqueId());
                    player.sendMessage(Component.text(prefix() + " Wyciszono alerty cheatow na Twoim czacie.", NamedTextColor.YELLOW));
                }
            }
            case "reload" -> {
                plugin.reloadConfig();
                sender.sendMessage(Component.text(prefix() + " Przeladowano config.yml BrutalGuard.", NamedTextColor.GREEN));
            }
            case "clear" -> {
                violations.clear();
                sender.sendMessage(Component.text(prefix() + " Wyczyszczono wszystkie punkty VL graczy.", NamedTextColor.GREEN));
            }
            case "testdiscord" -> {
                String url = cfg().getString("discord.webhook-url", "");
                if (!url.startsWith("https://discord.com/api/webhooks/") && !url.startsWith("https://discordapp.com/api/webhooks/")) {
                    sender.sendMessage(Component.text(prefix() + " Ustaw poprawny discord.webhook-url w config.yml!", NamedTextColor.RED));
                    return true;
                }
                sendDiscordEmbed(
                        "BrutalGuard | Test Discord",
                        "Testowe powiadomienie wyslane z serwera BrutalBox przez " + sender.getName() + ".",
                        2278750,
                        false,
                        sender.getName(),
                        "Status",
                        "Polaczono z Discordem"
                );
                sender.sendMessage(Component.text(prefix() + " Wyslano testowy embed na kanal Discord!", NamedTextColor.GREEN));
            }
            case "toggle" -> {
                if (args.length < 2 || !CHECK_IDS.contains(args[1].toLowerCase())) {
                    sender.sendMessage(Component.text("Dostepne moduly: " + String.join(", ", CHECK_IDS), NamedTextColor.YELLOW));
                    return true;
                }
                String id = args[1].toLowerCase();
                boolean next = !isCheckEnabled(id);
                cfg().set("checks." + id + ".enabled", next);
                plugin.saveConfig();
                sender.sendMessage(Component.text(prefix() + " Modul " + id + " jest teraz " + (next ? "WLACZONY" : "WYLACZONY") + ".", next ? NamedTextColor.GREEN : NamedTextColor.RED));
            }
            case "check" -> {
                if (args.length < 2) {
                    sender.sendMessage(Component.text("Uzycie: /ac check <gracz>", NamedTextColor.YELLOW));
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage(Component.text("Gracz jest offline.", NamedTextColor.RED));
                    return true;
                }
                Map<String, Integer> map = violations.getOrDefault(target.getUniqueId(), Map.of());
                sender.sendMessage(Component.text(prefix() + " Raport VL dla " + target.getName() + " [Ping: " + target.getPing() + "ms]:", NamedTextColor.GOLD));
                if (map.isEmpty()) {
                    sender.sendMessage(Component.text(" Brak wykrytych naruszen.", NamedTextColor.GREEN));
                } else {
                    map.forEach((k, v) -> sender.sendMessage(Component.text(" - " + k + ": " + v + "/" + getMaxVl(k, 6) + " VL", NamedTextColor.RED)));
                }
            }
            default -> {
                if (sender instanceof Player player) openControlPanel(player);
            }
        }
        return true;
    }

    public boolean handleAntiBotCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission(staffPermission())) {
            sender.sendMessage(Component.text("Brak uprawnien (" + staffPermission() + ").", NamedTextColor.RED));
            return true;
        }
        if (args.length == 0) {
            if (sender instanceof Player player) {
                openControlPanel(player);
            } else {
                sender.sendMessage("AntiBot=" + cfg().getBoolean("antibot.enabled") + " Lockdown=" + isLockdownActive() + " BlockedBots=" + blockedBotsTotal.get());
            }
            return true;
        }
        if (args[0].equalsIgnoreCase("lockdown")) {
            boolean next = args.length >= 2 ? args[1].equalsIgnoreCase("on") : !isLockdownActive();
            cfg().set("antibot.manual-lockdown", next);
            if (!next) autoLockdownUntilMs = 0L;
            plugin.saveConfig();
            alertBotStaff((next ? "RECZNIE WLACZONO" : "WYLACZONO") + " Tryb Oblężenia Anti-Bot przez " + sender.getName() + ".");
            return true;
        }
        if (args[0].equalsIgnoreCase("stats")) {
            sender.sendMessage(Component.text(prefix() + " Zablokowane boty: " + blockedBotsTotal.get() + " | Tryb blokady: " + (isLockdownActive() ? "AKTYWNY" : "Czuwanie"), NamedTextColor.AQUA));
            return true;
        }
        return true;
    }

    public void openControlPanel(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, Component.text(PANEL_TITLE, NamedTextColor.DARK_GRAY));
        ItemStack frame = makeGlass(Material.BLACK_STAINED_GLASS_PANE);
        for (int i = 0; i < 54; i++) inv.setItem(i, frame);

        // Wiersz 1: Moduly Anti-Cheat (sloty 10..17)
        for (int i = 0; i < CHECK_IDS.size(); i++) {
            String id = CHECK_IDS.get(i);
            boolean on = isCheckEnabled(id);
            ItemStack item = new ItemStack(on ? Material.LIME_DYE : Material.RED_DYE);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.displayName(Component.text("AC: " + id.toUpperCase() + (on ? " [WLACZONY]" : " [WYLACZONY]"),
                        on ? NamedTextColor.GREEN : NamedTextColor.RED, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
                meta.lore(List.of(
                        Component.text("Limit VL: " + getMaxVl(id, 6) + " | Kara: " + getPunishment(id), NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false),
                        Component.text("Prog: " + getThreshold(id, 1.0), NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false),
                        Component.empty(),
                        Component.text("LPM: Wlacz / Wylacz modul", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false),
                        Component.text("PPM: Zmien kare (Alert -> Setback -> Kick -> TempBan)", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
                ));
                item.setItemMeta(meta);
            }
            inv.setItem(10 + i, item);
        }

        // Wiersz 3: Kontrola Anti-Bot (sloty 28..34)
        boolean abOn = cfg().getBoolean("antibot.enabled", true);
        boolean lockOn = isLockdownActive();
        int maxJoins = cfg().getInt("antibot.max-joins-per-second", 6);
        boolean pingReq = cfg().getBoolean("antibot.require-server-list-ping", true);
        boolean moveChat = cfg().getBoolean("antibot.require-movement-to-chat", true);
        int maxIp = cfg().getInt("antibot.max-accounts-per-ip", 3);
        boolean nameFilter = cfg().getBoolean("antibot.block-suspicious-names", true);

        inv.setItem(28, toggleItem(abOn, Material.SHIELD, "Anti-Bot: Globalna Ochrona", "LPM: Wlacz / Wylacz Anti-Bot"));
        inv.setItem(29, toggleItem(lockOn, Material.REDSTONE_BLOCK, "TRYB ATAKU BOTOW (Lockdown)", "Blokuje nowych nieznanych graczy · LPM przelacz"));
        inv.setItem(30, infoItem(Material.CLOCK, "Limit wejsc/sekunde: " + maxJoins + "/s", NamedTextColor.AQUA,
                List.of("Powyzej uruchamia automatyczna blokade", "LPM: -1/s  |  PPM: +1/s")));
        inv.setItem(31, toggleItem(pingReq, Material.COMPASS, "Wymagaj Ping Listy Serwerow", "Odrzuca boty bez odswiezenia listy · LPM przelacz"));
        inv.setItem(32, toggleItem(moveChat, Material.IRON_BOOTS, "Wymagaj ruchu przed czatem", "Bot nie napisze nic bez kroku 1.5 bl. · LPM przelacz"));
        inv.setItem(33, infoItem(Material.PLAYER_HEAD, "Maks. kont z 1 IP: " + maxIp, NamedTextColor.YELLOW,
                List.of("Chroni przed masowym laczeniem z proxy", "LPM: -1  |  PPM: +1")));
        inv.setItem(34, toggleItem(nameFilter, Material.NAME_TAG, "Blokada podejrzanych nickow botow", "Odrzuca generowane nicki botow · LPM przelacz"));

        // Dolny pasek administracji
        boolean myAlertsOn = !mutedAlerts.contains(player.getUniqueId());
        boolean discordOn = cfg().getBoolean("discord.enabled", false);
        inv.setItem(46, toggleItem(myAlertsOn, Material.BELL, "Alerty Cheatow na Czacie", "Odbieraj powiadomienia z klikanym /tp · LPM przelacz"));
        inv.setItem(47, toggleItem(discordOn, Material.OBSERVER, "Alerty Discord Webhook", "Wysylaj embedy na kanal Discord · LPM przelacz"));
        inv.setItem(48, infoItem(Material.BOOK, "Ostatnie alerty (" + recentAlerts.size() + ")", NamedTextColor.GOLD,
                List.of("LPM: Otworz liste wykrytych graczy i botow")));
        inv.setItem(50, infoItem(Material.MILK_BUCKET, "Wyczysc punkty VL graczy", NamedTextColor.WHITE,
                List.of("LPM: Resetuje licznik naruszen online")));
        inv.setItem(52, infoItem(Material.REPEATER, "Zapisz i Przeladuj Config", NamedTextColor.GREEN,
                List.of("Zablokowane boty od startu: " + blockedBotsTotal.get(), "LPM: Zapisz config.yml")));
        inv.setItem(53, infoItem(Material.BARRIER, "Zamknij panel", NamedTextColor.RED, List.of("Kliknij, aby wyjsc")));

        player.openInventory(inv);
    }

    private void openAlertsLogGui(Player player) {
        Inventory inv = Bukkit.createInventory(null, 36, Component.text(LOGS_TITLE, NamedTextColor.DARK_GRAY));
        ItemStack pane = makeGlass(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < 36; i++) inv.setItem(i, pane);

        int slot = 0;
        for (String entry : recentAlerts) {
            if (slot >= 27) break;
            inv.setItem(slot++, infoItem(Material.PAPER, entry, NamedTextColor.YELLOW, List.of("Wpis logu BrutalGuard")));
        }

        inv.setItem(31, infoItem(Material.ARROW, "Powrot do panelu /ac", NamedTextColor.AQUA, List.of("Kliknij, aby wrocic")));
        player.openInventory(inv);
    }

    private ItemStack toggleItem(boolean active, Material mat, String name, String hint) {
        return infoItem(mat, name + (active ? " [WLACZONE]" : " [WYLACZONE]"),
                active ? NamedTextColor.GREEN : NamedTextColor.RED, List.of(hint));
    }

    private ItemStack infoItem(Material mat, String name, NamedTextColor color, List<String> loreLines) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name, color, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String line : loreLines) {
                lore.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack makeGlass(Material pane) {
        ItemStack stack = new ItemStack(pane);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(" "));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    @EventHandler
    public void onPanelClick(InventoryClickEvent event) {
        String title = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        if (!title.equals(PANEL_TITLE) && !title.equals(LOGS_TITLE)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        int slot = event.getRawSlot();
        if (title.equals(LOGS_TITLE)) {
            if (slot == 31) openControlPanel(player);
            return;
        }

        if (slot >= 10 && slot < 10 + CHECK_IDS.size()) {
            String id = CHECK_IDS.get(slot - 10);
            if (event.getClick() == ClickType.RIGHT) {
                List<String> cycle = List.of("ALERT_ONLY", "SETBACK", "KICK", "TEMPBAN");
                int idx = cycle.indexOf(getPunishment(id));
                String next = cycle.get((idx + 1) % cycle.size());
                cfg().set("checks." + id + ".punishment", next);
            } else {
                cfg().set("checks." + id + ".enabled", !isCheckEnabled(id));
            }
            plugin.saveConfig();
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
            openControlPanel(player);
            return;
        }

        switch (slot) {
            case 28 -> cfg().set("antibot.enabled", !cfg().getBoolean("antibot.enabled", true));
            case 29 -> {
                boolean next = !isLockdownActive();
                cfg().set("antibot.manual-lockdown", next);
                if (!next) autoLockdownUntilMs = 0L;
                alertBotStaff((next ? "WLACZONO" : "WYLACZONO") + " recznie Tryb Blokady Anti-Bot (" + player.getName() + ").");
            }
            case 30 -> {
                int cur = cfg().getInt("antibot.max-joins-per-second", 6);
                int next = event.getClick() == ClickType.RIGHT ? Math.min(30, cur + 1) : Math.max(2, cur - 1);
                cfg().set("antibot.max-joins-per-second", next);
            }
            case 31 -> cfg().set("antibot.require-server-list-ping", !cfg().getBoolean("antibot.require-server-list-ping", true));
            case 32 -> cfg().set("antibot.require-movement-to-chat", !cfg().getBoolean("antibot.require-movement-to-chat", true));
            case 33 -> {
                int cur = cfg().getInt("antibot.max-accounts-per-ip", 3);
                int next = event.getClick() == ClickType.RIGHT ? Math.min(10, cur + 1) : Math.max(1, cur - 1);
                cfg().set("antibot.max-accounts-per-ip", next);
            }
            case 34 -> cfg().set("antibot.block-suspicious-names", !cfg().getBoolean("antibot.block-suspicious-names", true));
            case 46 -> {
                if (mutedAlerts.contains(player.getUniqueId())) mutedAlerts.remove(player.getUniqueId());
                else mutedAlerts.add(player.getUniqueId());
            }
            case 47 -> cfg().set("discord.enabled", !cfg().getBoolean("discord.enabled", false));
            case 48 -> {
                openAlertsLogGui(player);
                return;
            }
            case 50 -> {
                violations.clear();
                player.sendMessage(Component.text(prefix() + " Wyczyszczono liczniki VL graczy.", NamedTextColor.GREEN));
            }
            case 52 -> {
                plugin.saveConfig();
                plugin.reloadConfig();
                player.sendMessage(Component.text(prefix() + " Zapisano ustawienia Anti-Cheat i Anti-Bot.", NamedTextColor.GREEN));
            }
            case 53 -> {
                player.closeInventory();
                return;
            }
            default -> {
                return;
            }
        }
        plugin.saveConfig();
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
        openControlPanel(player);
    }

    // =========================================================================
    // ANTI-BOT: PreLogin, Ping List, Same-IP Limit, Chat Movement Verification
    // =========================================================================

    @EventHandler
    public void onServerPing(ServerListPingEvent event) {
        if (event.getAddress() != null) {
            pingedIps.put(event.getAddress().getHostAddress(), System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (!cfg().getBoolean("antibot.enabled", true)) return;

        long now = System.currentTimeMillis();
        long sec = now / 1000L;
        if (sec != currentJoinSecondEpoch) {
            currentJoinSecondEpoch = sec;
            joinsInCurrentSecond.set(0);
        }
        int rate = joinsInCurrentSecond.incrementAndGet();
        int maxJoins = cfg().getInt("antibot.max-joins-per-second", 6);
        if (rate >= maxJoins && !isLockdownActive()) {
            int lockSec = cfg().getInt("antibot.lockdown-duration-sec", 45);
            autoLockdownUntilMs = now + (lockSec * 1000L);
            Bukkit.getScheduler().runTask(plugin, () ->
                    alertBotStaff("Wykryto atak " + rate + " wejsc/s! Uruchomiono BLOKADE na " + lockSec + "s."));
        }

        String name = event.getName();
        String ip = event.getAddress() != null ? event.getAddress().getHostAddress() : "unknown";

        if (isLockdownActive()) {
            blockedBotsTotal.incrementAndGet();
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("BrutalGuard Anti-Bot: Trwa ochrona przed atakiem botow. Odczekaj chwile i sprobuj ponownie.", NamedTextColor.RED));
            return;
        }

        if (cfg().getBoolean("antibot.block-suspicious-names", true) && BOT_NAME_PATTERN.matcher(name).matches()) {
            blockedBotsTotal.incrementAndGet();
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("BrutalGuard Anti-Bot: Wykryto niedozwolony wzorzec nicku bota.", NamedTextColor.RED));
            Bukkit.getScheduler().runTask(plugin, () -> alertBotStaff("Zablokowano bota " + name + " (wzorzec nicku)."));
            return;
        }

        int maxPerIp = cfg().getInt("antibot.max-accounts-per-ip", 3);
        int sameIpOnline = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getAddress() != null && p.getAddress().getAddress() != null
                    && p.getAddress().getAddress().getHostAddress().equals(ip)) {
                sameIpOnline++;
            }
        }
        if (sameIpOnline >= maxPerIp) {
            blockedBotsTotal.incrementAndGet();
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("BrutalGuard Anti-Bot: Za duzo kont polaczonych z tego samego IP (limit " + maxPerIp + ").", NamedTextColor.RED));
            Bukkit.getScheduler().runTask(plugin, () -> alertBotStaff("Odrzucono " + name + " (limit " + maxPerIp + " kont z IP " + ip + ")."));
            return;
        }

        if (cfg().getBoolean("antibot.require-server-list-ping", true)) {
            Long lastPing = pingedIps.get(ip);
            if (lastPing == null || (now - lastPing) > 180_000L) {
                blockedBotsTotal.incrementAndGet();
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        Component.text("BrutalGuard Anti-Bot: Odswiez liste serwerow przed wejsciem na BrutalBox.", NamedTextColor.YELLOW));
                Bukkit.getScheduler().runTask(plugin, () -> alertBotStaff("Odrzucono " + name + " (brak pingowania listy serwerow)."));
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        joinLocations.put(p.getUniqueId(), p.getLocation());
        lastSafeLocations.put(p.getUniqueId(), p.getLocation());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        violations.remove(id);
        clickWindows.remove(id);
        packetWindows.remove(id);
        placeWindows.remove(id);
        airStartTimes.remove(id);
        lastSafeLocations.remove(id);
        lastDamageTimes.remove(id);
        joinLocations.remove(id);
        verifiedMovePlayers.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (hasBypass(player)) return;
        if (cfg().getBoolean("antibot.enabled", true)
                && cfg().getBoolean("antibot.require-movement-to-chat", true)
                && !verifiedMovePlayers.contains(player.getUniqueId())) {
            event.setCancelled(true);
            player.sendMessage(Component.text("BrutalGuard Anti-Bot: Przejdz kilka krokow na spawnie, aby odblokowac czat.", NamedTextColor.YELLOW));
        }
    }

    // =========================================================================
    // ANTI-CHEAT: KillAura, Reach, AutoClicker, Fly, Speed, AntiKB, Timer, Scaffold
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamageByPlayer(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker) || hasBypass(attacker)) return;
        long now = System.currentTimeMillis();

        // 1. AutoClicker / CPS
        if (isCheckEnabled("autoclicker")) {
            Deque<Long> clicks = clickWindows.computeIfAbsent(attacker.getUniqueId(), k -> new ArrayDeque<>());
            clicks.addLast(now);
            while (!clicks.isEmpty() && now - clicks.peekFirst() > 1000L) clicks.pollFirst();
            int limit = (int) getThreshold("autoclicker", 18);
            if (clicks.size() > limit) {
                if (shouldCancel("autoclicker")) event.setCancelled(true);
                flagPlayer(attacker, "autoclicker", "AutoClicker / Macro", clicks.size() + " CPS (limit " + limit + ")");
            }
        }

        // 2. Reach
        if (isCheckEnabled("reach")) {
            double maxReach = getThreshold("reach", 3.35) + (attacker.getPing() * 0.0025) + 0.45;
            Vector targetCenter = event.getEntity().getBoundingBox().getCenter();
            double dist = attacker.getEyeLocation().toVector().distance(targetCenter);
            if (dist > maxReach) {
                if (shouldCancel("reach")) event.setCancelled(true);
                flagPlayer(attacker, "reach", "Reach", String.format("%.2f bl. (limit %.2f)", dist - 0.45, getThreshold("reach", 3.35)));
            }
        }

        // 3. KillAura (kat patrzenia)
        if (isCheckEnabled("killaura")) {
            Vector toTarget = event.getEntity().getBoundingBox().getCenter().subtract(attacker.getEyeLocation().toVector());
            if (toTarget.lengthSquared() > 0.2) {
                double angleDeg = Math.toDegrees(attacker.getEyeLocation().getDirection().angle(toTarget));
                double maxAngle = getThreshold("killaura", 105.0);
                if (angleDeg > maxAngle) {
                    if (shouldCancel("killaura")) event.setCancelled(true);
                    flagPlayer(attacker, "killaura", "KillAura / Snap", String.format("Kat %.0f deg (limit %.0f)", angleDeg, maxAngle));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDamaged(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player victim) {
            lastDamageTimes.put(victim.getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Location from = event.getFrom();
        Location to = event.getTo();
        long now = System.currentTimeMillis();

        // Odblokuj czat po ruchu >= 1.5 bloku
        if (!verifiedMovePlayers.contains(id)) {
            Location joinLoc = joinLocations.get(id);
            if (joinLoc != null && joinLoc.getWorld() == to.getWorld() && joinLoc.distanceSquared(to) >= 2.25) {
                verifiedMovePlayers.add(id);
            }
        }

        if (hasBypass(player)) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;

        // 4. Timer / PacketFlood
        if (isCheckEnabled("timer")) {
            Deque<Long> pkts = packetWindows.computeIfAbsent(id, k -> new ArrayDeque<>());
            pkts.addLast(now);
            while (!pkts.isEmpty() && now - pkts.peekFirst() > 1000L) pkts.pollFirst();
            int limit = (int) getThreshold("timer", 24);
            if (pkts.size() > limit) {
                if (shouldCancel("timer")) event.setTo(from);
                flagPlayer(player, "timer", "Timer / PacketFlood", pkts.size() + " pkt/s (limit " + limit + ")");
            }
        }

        // Wyjatki dla Elytry, pojazdu, lewitacji i wody
        if (player.isGliding() || player.getAllowFlight() || player.isInsideVehicle()
                || player.hasPotionEffect(PotionEffectType.LEVITATION) || player.isInWater()) {
            airStartTimes.remove(id);
            lastSafeLocations.put(id, to);
            return;
        }

        double horizDist = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
        double deltaY = to.getY() - from.getY();
        Block below = to.clone().subtract(0, 0.35, 0).getBlock();
        boolean grounded = !below.getType().isAir() && !below.isPassable();

        if (grounded) {
            airStartTimes.remove(id);
            lastSafeLocations.put(id, to);
        } else {
            airStartTimes.putIfAbsent(id, now);
            long airMs = now - airStartTimes.get(id);
            long recentHit = now - lastDamageTimes.getOrDefault(id, 0L);

            // 5. Fly
            if (isCheckEnabled("fly") && recentHit > 1500L) {
                long maxAirMs = (long) (getThreshold("fly", 1.4) * 1000.0);
                if (airMs > maxAirMs && deltaY >= -0.02) {
                    if (shouldCancel("fly")) {
                        Location safe = lastSafeLocations.get(id);
                        if (safe != null) event.setTo(safe);
                    }
                    flagPlayer(player, "fly", "Fly / AirJump", String.format("%.1fs w powietrzu", airMs / 1000.0));
                }
            }
        }

        // 6. Speed / Bhop
        if (isCheckEnabled("speed") && now - lastDamageTimes.getOrDefault(id, 0L) > 1500L) {
            double potionMult = 1.0;
            PotionEffect speedEff = player.getPotionEffect(PotionEffectType.SPEED);
            if (speedEff != null) potionMult += 0.22 * (speedEff.getAmplifier() + 1);
            if (below.getType().name().contains("ICE")) potionMult *= 1.45;
            double maxHoriz = 0.62 * potionMult * getThreshold("speed", 1.18);
            if (horizDist > maxHoriz) {
                if (shouldCancel("speed")) event.setTo(from);
                flagPlayer(player, "speed", "Speed / Bhop", String.format("Predkosc %.2f (limit %.2f)", horizDist, maxHoriz));
            }
        }

        // 7. AntiKnockback (uproszczone wykrywanie braku reakcji po trafieniu)
        if (isCheckEnabled("antikb")) {
            long sinceHit = now - lastDamageTimes.getOrDefault(id, 0L);
            if (sinceHit > 140L && sinceHit < 220L && horizDist < 0.02 && player.getVelocity().lengthSquared() < 0.01) {
                flagPlayer(player, "antikb", "AntiKnockback", "Brak odrzutu po trafieniu PvP");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (hasBypass(player) || !isCheckEnabled("scaffold")) return;
        long now = System.currentTimeMillis();

        Deque<Long> places = placeWindows.computeIfAbsent(player.getUniqueId(), k -> new ArrayDeque<>());
        places.addLast(now);
        while (!places.isEmpty() && now - places.peekFirst() > 1000L) places.pollFirst();

        int maxPerSec = (int) getThreshold("scaffold", 12);
        boolean underFeet = event.getBlockPlaced().getY() == player.getLocation().getBlockY() - 1;
        boolean impossibleAngle = underFeet && player.getLocation().getPitch() < 35.0f && player.isSprinting();
        if (places.size() > maxPerSec || impossibleAngle) {
            if (shouldCancel("scaffold")) event.setCancelled(true);
            flagPlayer(player, "scaffold", "Scaffold / FastPlace", places.size() + " bl./s · pitch=" + (int) player.getLocation().getPitch());
        }
    }

    private void flagPlayer(Player player, String checkId, String checkName, String details) {
        Map<String, Integer> map = violations.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>());
        int vl = map.getOrDefault(checkId, 0) + 1;
        map.put(checkId, vl);
        int maxVl = getMaxVl(checkId, 6);
        int ping = player.getPing();

        String plainMsg = prefix() + " " + player.getName() + " podejrzany o " + checkName + " (VL " + vl + "/" + maxVl + ") · " + details + " [" + ping + "ms]";
        addLogEntry(plainMsg);

        if (cfg().getBoolean("staff-alerts-enabled", true)) {
            Component alert = Component.text(prefix() + " ", NamedTextColor.RED, TextDecoration.BOLD)
                    .append(Component.text(player.getName(), NamedTextColor.WHITE, TextDecoration.BOLD))
                    .append(Component.text(" podejrzany o ", NamedTextColor.GRAY))
                    .append(Component.text(checkName, NamedTextColor.GOLD, TextDecoration.BOLD))
                    .append(Component.text(" (VL " + vl + "/" + maxVl + ")", NamedTextColor.RED))
                    .append(Component.text(" · " + details + " [" + ping + "ms]", NamedTextColor.DARK_GRAY))
                    .hoverEvent(HoverEvent.showText(Component.text("Kliknij, aby przeteleportowac sie do " + player.getName() + " (/tp)", NamedTextColor.YELLOW)))
                    .clickEvent(ClickEvent.runCommand("/tp " + player.getName()));

            for (Player staff : Bukkit.getOnlinePlayers()) {
                if (staff.hasPermission(staffPermission()) && !mutedAlerts.contains(staff.getUniqueId())) {
                    staff.sendMessage(alert);
                }
            }
        }
        if (cfg().getBoolean("console-logging", true)) {
            plugin.getLogger().warning(plainMsg);
        }

        boolean punished = vl >= maxVl;
        String punishment = getPunishment(checkId);
        int minVlDiscord = cfg().getInt("discord.min-vl-to-discord", 3);
        boolean sendDiscordAlert = cfg().getBoolean("discord.send-on-cheat-alert", true) && vl >= minVlDiscord;
        boolean sendDiscordPunish = cfg().getBoolean("discord.send-on-punishment", true) && punished && (punishment.equals("KICK") || punishment.equals("TEMPBAN"));

        if (cfg().getBoolean("discord.enabled", false) && (sendDiscordAlert || sendDiscordPunish)) {
            sendDiscordEmbed(
                    sendDiscordPunish ? "Kara Anti-Cheat (" + punishment + ")" : "Alert Anti-Cheat · " + checkName,
                    plainMsg,
                    sendDiscordPunish ? 15158332 : 16098851,
                    sendDiscordPunish,
                    player.getName(),
                    "Poziom VL / Szczegoly",
                    "VL " + vl + "/" + maxVl + " | " + details
            );
        }

        if (punished) {
            map.put(checkId, 0);
            switch (punishment) {
                case "SETBACK" -> {
                    Location safe = lastSafeLocations.get(player.getUniqueId());
                    if (safe != null) player.teleport(safe);
                }
                case "KICK" -> Bukkit.getScheduler().runTask(plugin, () ->
                        player.kick(Component.text("BrutalGuard: Wykryto niedozwolone modyfikacje (" + checkName + ").", NamedTextColor.RED)));
                case "TEMPBAN" -> {
                    int mins = cfg().getInt("tempban-minutes", 30);
                    Date expires = new Date(System.currentTimeMillis() + (mins * 60_000L));
                    Bukkit.getScheduler().runTask(plugin, () ->
                            player.banPlayer("BrutalGuard Anti-Cheat (" + checkName + ")", expires, "BrutalGuard", true));
                }
                default -> { }
            }
        }
    }

    private void alertBotStaff(String message) {
        String full = prefix() + " [ANTI-BOT] " + message;
        addLogEntry(full);
        if (cfg().getBoolean("discord.enabled", false) && cfg().getBoolean("discord.send-on-antibot-wave", true)) {
            sendDiscordEmbed(
                    "BrutalGuard | Ochrona Anti-Bot",
                    full,
                    3719160,
                    true,
                    "Anti-Bot",
                    "Zablokowane polaczenia",
                    String.valueOf(blockedBotsTotal.get())
            );
        }
        if (!cfg().getBoolean("antibot.alert-staff", true)) return;
        Component alert = Component.text(prefix() + " [ANTI-BOT] ", NamedTextColor.AQUA, TextDecoration.BOLD)
                .append(Component.text(message, NamedTextColor.WHITE));
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission(staffPermission()) && !mutedAlerts.contains(staff.getUniqueId())) {
                staff.sendMessage(alert);
            }
        }
        plugin.getLogger().warning(full);
    }

    private void sendDiscordEmbed(
            String title, String description, int colorDecimal, boolean pingRole,
            String playerName, String extraFieldName, String extraFieldValue
    ) {
        String url = cfg().getString("discord.webhook-url", "").trim();
        if (!url.startsWith("https://discord.com/api/webhooks/") && !url.startsWith("https://discordapp.com/api/webhooks/")) {
            return;
        }
        String botName = cfg().getString("discord.bot-username", "BrutalGuard");
        String roleId = cfg().getString("discord.role-ping-id", "").replaceAll("[^0-9]", "");
        String content = (pingRole && !roleId.isEmpty()) ? "<@&" + roleId + "> " + title : "";

        String json = "{"
                + "\"username\":\"" + escapeJson(botName) + "\","
                + "\"content\":\"" + escapeJson(content) + "\","
                + "\"embeds\":[{"
                + "\"title\":\"" + escapeJson(title) + "\","
                + "\"description\":\"" + escapeJson(description) + "\","
                + "\"color\":" + colorDecimal + ","
                + "\"fields\":["
                + "{\"name\":\"Cel\",\"value\":\"" + escapeJson(playerName) + "\",\"inline\":true},"
                + "{\"name\":\"" + escapeJson(extraFieldName) + "\",\"value\":\"" + escapeJson(extraFieldValue) + "\",\"inline\":true}"
                + "]"
                + "}]"
                + "}";

        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(5))
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            httpClient.sendAsync(req, HttpResponse.BodyHandlers.discarding());
        } catch (Exception ex) {
            plugin.getLogger().warning("Blad wysylania webhooka Discord: " + ex.getMessage());
        }
    }

    private String escapeJson(String input) {
        if (input == null) return "";
        return input
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", " ")
                .replace("\r", "");
    }

    private void addLogEntry(String msg) {
        String stamped = "[" + LocalTime.now().format(TIME_FMT) + "] " + msg;
        recentAlerts.addFirst(stamped);
        while (recentAlerts.size() > 30) recentAlerts.removeLast();
    }
}
