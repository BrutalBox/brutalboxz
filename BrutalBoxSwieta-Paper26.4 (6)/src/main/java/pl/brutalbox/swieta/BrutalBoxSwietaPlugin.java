package pl.brutalbox.swieta;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * BrutalBoxSwieta — Kompletny plugin Paper 26.4 dla serwera BrutalBox (IceHost)
 * Zawiera:
 *  - 12 Swiatecznych Setow w stylu RapY (tylko glowka postaci + farbowana zbroja skorzana + miecz + kilof + elytra + unikat)
 *  - Sklep PvP /sklep (GUI 36 slotow, obsuga LPM 1x / PPM pakiet, Vault Economy)
 *  - Afisz eventowy /afisz oraz GUI przegladu /sety
 */
public final class BrutalBoxSwietaPlugin extends JavaPlugin implements Listener {

    private static final String SHOP_TITLE = "» BrutalBox | Sklep PvP";
    private static final String SETS_TITLE = "BrutalBox | 12 Setow Swiatecznych";
    private static final String CURRENCY = "Monet";

    private final Map<Integer, ShopEntry> shopEntries = new HashMap<>();
    private final Map<String, SetSpec> christmasSets = new LinkedHashMap<>();
    private final Map<UUID, Long> abilityCooldowns = new HashMap<>();

    private NamespacedKey uniqueTagKey;
    private Economy economy;
    private BrutalBoxGuardManager guardManager;

    private record ShopEntry(Material material, int amount, int price, String name, String desc, String hex) {}

    private record SetSpec(
            int index, String id, String name, String character, String skinName, String hex,
            int chestRgb, int legsRgb, int bootsRgb,
            String swordName, String pickaxeName, String elytraName,
            String uniqueName, Material uniqueMat,
            int protLvl, int sharpLvl, int effLvl, String bonusTitle
    ) {}

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.uniqueTagKey = new NamespacedKey(this, "brutalbox_unique");
        setupEconomy();
        registerShopItems();
        registerAllSets();
        this.guardManager = new BrutalBoxGuardManager(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(guardManager, this);
        getLogger().info("BrutalBoxSwieta + BrutalGuard (Paper 26.4) wlaczony: " + christmasSets.size() + " setow RapY, sklep /sklep i pelny Anti-Cheat/Anti-Bot (/ac).");
    }

    private void setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp != null) economy = rsp.getProvider();
    }

    private void registerShopItems() {
        registerShopItem(10, Material.ENCHANTED_GOLDEN_APPLE, 1, 120, "Zaklęte Złote Jabłko (Kox)", "Absorpcja IV, Regeneracja II i Odporność", "#FACC15");
        registerShopItem(11, Material.GOLDEN_APPLE, 4, 80, "Złote Jabłko (Refil)", "4x Złote Jabłko do szybkiej wymiany ciosów", "#FDE047");
        registerShopItem(12, Material.ENDER_PEARL, 4, 90, "Perła Endu", "4x Perła do błyskawicznego pościgu lub ucieczki", "#2DD4BF");
        registerShopItem(13, Material.TOTEM_OF_UNDYING, 1, 180, "Totem Nieśmiertelności", "Ratuje życie w drugiej ręce na strefie PvP", "#F59E0B");
        registerShopItem(14, Material.FIREWORK_ROCKET, 16, 35, "Fajerwerki do Elytry", "16x Rakieta lotnicza bez wybuchu (Czas lotu 1)", "#F87171");
        registerShopItem(15, Material.POTION, 1, 75, "Mikstura Siły II (1:30)", "Zwiększa obrażenia zadawane mieczem na 90s", "#EF4444");
        registerShopItem(16, Material.POTION, 1, 60, "Mikstura Szybkości II (1:30)", "Zwiększa szybkość ruchu i wyjść ze strefy", "#38BDF8");
        registerShopItem(19, Material.SNOWBALL, 2, 95, "Śnieżny Granat Anty-Elytra", "Przerywa lot Elytrą i spowalnia przeciwnika", "#38BDF8");
        registerShopItem(20, Material.BLAZE_ROD, 1, 140, "Cukrowa Laska Regeneracji", "PPM leczy +4 serca i usuwa truciznę (CD 18s)", "#F43F5E");
        registerShopItem(21, Material.BREEZE_ROD, 1, 260, "Berło Śnieżnej Zamieci", "Odpycha wrogów w promieniu 5 kratek (CD 25s)", "#0EA5E9");
        registerShopItem(22, Material.ENDER_PEARL, 1, 210, "Kula Bezpiecznego Powrotu", "Teleport perłą bez obrażeń od upadku + Szybkość I", "#22D3EE");
        registerShopItem(23, Material.CHORUS_FRUIT, 4, 110, "Owoc Refrenu (Anty-Klatka)", "4x Teleportuje z pułapek i zamkniętych boxów", "#C084FC");
        registerShopItem(24, Material.BUNDLE, 1, 390, "Zimowy Pakiet Startowy PvP", "Zawiera: 1x Kox, 4x Refil, 4x Perła, 1x Totem", "#FB7185");
        registerShopItem(25, Material.TRIPWIRE_HOOK, 1, 350, "Klucz do Skrzyni Bieguna", "Otwiera Skrzynię z 12 Setami Świątecznymi", "#EAB308");
    }

    private void registerShopItem(int slot, Material mat, int amount, int price, String name, String desc, String hex) {
        shopEntries.put(slot, new ShopEntry(mat, amount, price, name, desc, hex));
    }

    private void registerAllSets() {
        registerChristmasSet(0, "balwan", "Set Bałwana", "Bałwan Śnieżny", "BoxPvP_Balwan", "#38BDF8", 16317180, 14742270, 3718648, "Miecz Sopel Bałwana", "Kilof Śnieżnego Drążenia", "Elytra Skrzydła Zamieci", "Serce Wiecznego Bałwana", Material.SNOWBALL, 5, 6, 6, "Zimny Pancerz");
        registerChristmasSet(1, "piernik", "Set Piernika", "Piernikowy Ludzik", "BoxPvP_Piernik", "#F59E0B", 9584654, 11817737, 7877903, "Karmelowy Kordelas Piernika", "Kilof Kruszyciela Lukru", "Elytra Ciasteczkowe Lotki", "Totem Chrupiącego Piernika", Material.TOTEM_OF_UNDYING, 5, 6, 7, "Chrupiąca Regeneracja");
        registerChristmasSet(2, "elf", "Set Elfa", "Świąteczny Elf", "BoxPvP_Elf", "#22C55E", 1483594, 1409085, 14427686, "Sztylet Warsztatu Elfa", "Kilof Precyzji Elfa", "Elytra Powiew Warsztatu", "Sakiewka Zaczarowanych Prezentów", Material.BUNDLE, 5, 6, 6, "Zwinność Warsztatu");
        registerChristmasSet(3, "pinokio", "Set Pinokia", "Drewniany Pinokio", "BoxPvP_Pinokio", "#EAB308", 15381256, 14427686, 7877903, "Miecz Struga Drewna", "Kilof Dłuta Mistrza", "Elytra Skrzydła Marionetki", "Nos Prawdy i Kontrataku", Material.STICK, 6, 6, 7, "Drewniana Wytrzymałość");
        registerChristmasSet(4, "renifer", "Set Renifera", "Renifer Rudolf", "BoxPvP_Renifer", "#DC2626", 7877903, 6040844, 14427686, "Miecz Róg Rudolfa", "Kilof Północnej Ścieżki", "Elytra Zaprzęg Niebios", "Złoty Dzwonek Zaprzęgu", Material.BELL, 5, 6, 7, "Pęd Zaprzęgu");
        registerChristmasSet(5, "choinka", "Set Choinki", "Świąteczna Choinka", "BoxPvP_Choinka", "#10B981", 1409085, 1467700, 7877903, "Miecz Gałąź Świerku", "Kilof Leśnego Igliwia", "Elytra Korona Świerkowa", "Bombka Leczącego Blasku", Material.HEART_OF_THE_SEA, 6, 6, 7, "Blask Drzewka");
        registerChristmasSet(6, "mikolaj", "Set Mikołaja", "Święty Mikołaj", "BoxPvP_Mikolaj", "#E11D48", 14427686, 12131356, 988970, "Miecz Laska Świętego Mikołaja", "Kilof Kominowego Złota", "Elytra Sanny Ekspres", "Wór Bezdennych Łupów", Material.CHEST_MINECART, 7, 7, 8, "Błogosławieństwo Mikołaja");
        registerChristmasSet(7, "grinch", "Set Grincha", "Grinch Złodziej Świąt", "BoxPvP_Grinch", "#84CC16", 6660877, 5078031, 8703000, "Ostrze Złodzieja Świąt", "Kilof Zielonej Zazdrości", "Elytra Cień Kradzieży", "Zatruty Prezent Grincha", Material.EMERALD_BLOCK, 6, 7, 7, "Kradzież Świątecznej Mocy");
        registerChristmasSet(8, "kula-sniezna", "Set Kuli Śnieżnej", "Kula Śnieżna", "BoxPvP_KulaSniezna", "#0EA5E9", 3718648, 14742270, 3359061, "Miecz Kryształ Kuli", "Kilof Szklanej Kopuły", "Elytra Wirująca Zawierucha", "Kula Mroźnej Kopuły", Material.SNOW_BLOCK, 6, 6, 7, "Szklana Kopuła");
        registerChristmasSet(9, "gwiazda", "Set Gwiazdy", "Betlejemska Gwiazda", "BoxPvP_Gwiazda", "#FACC15", 16436245, 15381256, 13273604, "Miecz Promień Betlejemski", "Kilof Złotej Komety", "Elytra Skrzydła Blasku", "Odłamek Pierwszej Gwiazdki", Material.NETHER_STAR, 7, 7, 8, "Światło Pierwszej Gwiazdki");
        registerChristmasSet(10, "sniezynka", "Set Śnieżynki", "Kryształowa Śnieżynka", "BoxPvP_Sniezynka", "#22D3EE", 15792639, 6809849, 561586, "Miecz Kryształ Płatka", "Kilof Mroźnego Kryształu", "Elytra Mgiełka Szronu", "Runa Wiecznej Śnieżynki", Material.PRISMARINE_SHARD, 5, 6, 8, "Lekkość Szronu");
        registerChristmasSet(11, "pingwin", "Set Pingwina", "Cesarski Pingwin", "BoxPvP_Pingwin", "#FB923C", 988970, 1976635, 16347926, "Miecz Dziób Cesarza", "Kilof Lodowcowego Szelfu", "Elytra Płetwy Arktyczne", "Śliski Kamień Pingwina", Material.BLUE_ICE, 5, 6, 7, "Arktyczny Ślizg");
    }

    private void registerChristmasSet(
            int index, String id, String name, String character, String skinName, String hex,
            int chestRgb, int legsRgb, int bootsRgb,
            String swordName, String pickaxeName, String elytraName,
            String uniqueName, Material uniqueMat,
            int protLvl, int sharpLvl, int effLvl, String bonusTitle
    ) {
        christmasSets.put(id.toLowerCase(), new SetSpec(
                index, id, name, character, skinName, hex,
                chestRgb, legsRgb, bootsRgb,
                swordName, pickaxeName, elytraName,
                uniqueName, uniqueMat, protLvl, sharpLvl, effLvl, bonusTitle
        ));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase();

        if (cmd.equals("sklep")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Komenda tylko dla gracza.");
                return true;
            }
            openShopGui(player);
            return true;
        }

        if (cmd.equals("sety")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Komenda tylko dla gracza.");
                return true;
            }
            openSetsGui(player);
            return true;
        }

        if (cmd.equals("afisz")) {
            if (sender instanceof Player player) {
                sendPoster(player);
            } else {
                sender.sendMessage("BrutalBox — Świąteczny Event BrutalBox (15.12 – 06.01)");
            }
            return true;
        }

        if (cmd.equals("ac")) {
            return guardManager.handleAcCommand(sender, args);
        }

        if (cmd.equals("antibot")) {
            return guardManager.handleAntiBotCommand(sender, args);
        }

        if (cmd.equals("set")) {
            if (!sender.hasPermission("brutalbox.admin")) {
                sender.sendMessage(Component.text("Brak uprawnien (brutalbox.admin).", NamedTextColor.RED));
                return true;
            }
            if (args.length < 1) {
                sender.sendMessage(Component.text("Uzycie: /set <id_seta> [gracz]", NamedTextColor.YELLOW));
                return true;
            }
            SetSpec spec = christmasSets.get(args[0].toLowerCase());
            if (spec == null) {
                sender.sendMessage(Component.text("Nie znaleziono seta. Dostepne: " + String.join(", ", christmasSets.keySet()), NamedTextColor.RED));
                return true;
            }
            Player target = args.length >= 2 ? Bukkit.getPlayerExact(args[1]) : (sender instanceof Player p ? p : null);
            if (target == null) {
                sender.sendMessage(Component.text("Gracz jest offline.", NamedTextColor.RED));
                return true;
            }
            giveCompleteSet(target, spec);
            sender.sendMessage(Component.text("Nadano " + spec.name() + " (Styl RapY) graczowi " + target.getName() + ".", NamedTextColor.GREEN));
            return true;
        }
        return false;
    }

    private void sendPoster(Player player) {
        player.sendMessage(Component.text("========================================", NamedTextColor.DARK_GRAY));
        player.sendMessage(Component.text(" BrutalBox — Świąteczny Event BrutalBox", NamedTextColor.RED, TextDecoration.BOLD));
        player.sendMessage(Component.text(" Termin: 15.12 – 06.01 | Bossy: 18:00 i 21:00", NamedTextColor.AQUA));
        player.sendMessage(Component.text(" Zbieraj Płatki Śniegu i zdobądź 12 setów w stylu RapY (Główka + Skórzana zbroja)!", NamedTextColor.GOLD));
        player.sendMessage(Component.text(" 01. Set Bałwana (Bałwan Śnieżny) — Drop 8.5%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 02. Set Piernika (Piernikowy Ludzik) — Drop 8.0%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 03. Set Elfa (Świąteczny Elf) — Drop 7.5%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 04. Set Pinokia (Drewniany Pinokio) — Drop 6.5%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 05. Set Renifera (Renifer Rudolf) — Drop 6.0%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 06. Set Choinki (Świąteczna Choinka) — Drop 5.5%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 07. Set Mikołaja (Święty Mikołaj) — Drop 3.2%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 08. Set Grincha (Grinch Złodziej Świąt) — Drop 3.5%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 09. Set Kuli Śnieżnej (Kula Śnieżna) — Drop 5.0%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 10. Set Gwiazdy (Betlejemska Gwiazda) — Drop 2.5%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 11. Set Śnieżynki (Kryształowa Śnieżynka) — Drop 6.8%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 12. Set Pingwina (Cesarski Pingwin) — Drop 7.0%", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" NPC: Święty Mikołaj (Spawn /warp swieta)", NamedTextColor.GREEN));
        player.sendMessage(Component.text("========================================", NamedTextColor.DARK_GRAY));
    }

    private void openShopGui(Player player) {
        Inventory inv = Bukkit.createInventory(null, 36, Component.text(SHOP_TITLE, NamedTextColor.DARK_GRAY));

        ItemStack redPane = makeGlass(Material.RED_STAINED_GLASS_PANE);
        ItemStack whitePane = makeGlass(Material.WHITE_STAINED_GLASS_PANE);
        for (int i = 0; i < 36; i++) {
            inv.setItem(i, (i % 2 == 0) ? redPane : whitePane);
        }

        for (Map.Entry<Integer, ShopEntry> entry : shopEntries.entrySet()) {
            ShopEntry e = entry.getValue();
            if (entry.getKey() >= 36) continue;
            ItemStack stack = new ItemStack(e.material(), Math.min(64, Math.max(1, e.amount())));
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                TextColor accent = TextColor.fromHexString(e.hex());
                meta.displayName(Component.text(e.name(), accent != null ? accent : NamedTextColor.GOLD, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
                meta.lore(List.of(
                        Component.text(e.desc(), NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                        Component.empty(),
                        Component.text("LPM: Kup " + e.amount() + "x za " + e.price() + " " + CURRENCY, NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false),
                        Component.text("PPM: Kup 4x paczke za " + (e.price() * 4) + " " + CURRENCY, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
                ));
                stack.setItemMeta(meta);
            }
            inv.setItem(entry.getKey(), stack);
        }

        int bottomStart = 36 - 9;
        ItemStack setsShortcut = new ItemStack(Material.NETHER_STAR);
        ItemMeta sMeta = setsShortcut.getItemMeta();
        if (sMeta != null) {
            sMeta.displayName(Component.text("12 Setow Swiatecznych (/sety)", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            sMeta.lore(List.of(Component.text("Kliknij, aby zobaczyc glowki i zbroje skorzane", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
            setsShortcut.setItemMeta(sMeta);
        }
        inv.setItem(bottomStart + 3, setsShortcut);

        double bal = economy != null ? economy.getBalance(player) : 0;
        ItemStack wallet = new ItemStack(Material.SUNFLOWER);
        ItemMeta wMeta = wallet.getItemMeta();
        if (wMeta != null) {
            wMeta.displayName(Component.text("Twoje saldo: " + (int) bal + " " + CURRENCY, NamedTextColor.YELLOW, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            wallet.setItemMeta(wMeta);
        }
        inv.setItem(bottomStart + 4, wallet);

        ItemStack close = new ItemStack(Material.BARRIER);
        ItemMeta cMeta = close.getItemMeta();
        if (cMeta != null) {
            cMeta.displayName(Component.text("Zamknij sklep", NamedTextColor.RED).decoration(TextDecoration.ITALIC, false));
            close.setItemMeta(cMeta);
        }
        inv.setItem(36 - 1, close);

        player.openInventory(inv);
    }

    private void openSetsGui(Player player) {
        Inventory inv = Bukkit.createInventory(null, 36, Component.text(SETS_TITLE, NamedTextColor.DARK_GRAY));
        ItemStack border = makeGlass(Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        for (int i = 0; i < 36; i++) inv.setItem(i, border);

        int[] displaySlots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23};
        int idx = 0;
        for (SetSpec spec : christmasSets.values()) {
            if (idx >= displaySlots.length) break;
            ItemStack head = buildCharacterHead(spec);
            ItemMeta meta = head.getItemMeta();
            if (meta != null) {
                meta.lore(List.of(
                        Component.text("Postac: " + spec.character(), NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                        Component.text("Helm: Glowka | Dol: Skora RGB | Miecz | Kilof | Elytra", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false),
                        Component.text("Bonus: " + spec.bonusTitle(), NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false),
                        Component.empty(),
                        Component.text(player.hasPermission("brutalbox.admin") ? "Kliknij (Admin): Pobierz caly set" : "Uzyj /afisz, aby sprawdzic drop", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false)
                ));
                head.setItemMeta(meta);
            }
            inv.setItem(displaySlots[idx++], head);
        }

        ItemStack back = new ItemStack(Material.ARROW);
        ItemMeta bMeta = back.getItemMeta();
        if (bMeta != null) {
            bMeta.displayName(Component.text("Powrot do /sklep", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            back.setItemMeta(bMeta);
        }
        inv.setItem(31, back);

        player.openInventory(inv);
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

    private void giveCompleteSet(Player player, SetSpec spec) {
        TextColor accent = TextColor.fromHexString(spec.hex());
        Color chestColor = Color.fromRGB(spec.chestRgb());
        Color legsColor = Color.fromRGB(spec.legsRgb());
        Color bootsColor = Color.fromRGB(spec.bootsRgb());

        // 1. Tylko glowka postaci jako helm
        player.getInventory().addItem(buildCharacterHead(spec));

        // 2. Dol zbroi ze skory w kolorze postaci + atrybuty BoxPvP
        player.getInventory().addItem(buildDyedLeather(spec, Material.LEATHER_CHESTPLATE, "Skorzany Kubrak (" + spec.character() + ")", chestColor, 8.0, EquipmentSlotGroup.CHEST, accent));
        player.getInventory().addItem(buildDyedLeather(spec, Material.LEATHER_LEGGINGS, "Skorzane Spodnie (" + spec.character() + ")", legsColor, 6.0, EquipmentSlotGroup.LEGS, accent));
        player.getInventory().addItem(buildDyedLeather(spec, Material.LEATHER_BOOTS, "Skorzane Buty (" + spec.character() + ")", bootsColor, 3.0, EquipmentSlotGroup.FEET, accent));

        // 3. Miecz, Kilof, Elytra
        ItemStack sword = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta sm = sword.getItemMeta();
        if (sm != null) {
            sm.displayName(Component.text(spec.swordName(), accent, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            sm.addEnchant(Enchantment.SHARPNESS, spec.sharpLvl(), true);
            sm.addEnchant(Enchantment.UNBREAKING, 5, true);
            sword.setItemMeta(sm);
        }
        player.getInventory().addItem(sword);

        ItemStack pick = new ItemStack(Material.NETHERITE_PICKAXE);
        ItemMeta pm = pick.getItemMeta();
        if (pm != null) {
            pm.displayName(Component.text(spec.pickaxeName(), accent, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            pm.addEnchant(Enchantment.EFFICIENCY, spec.effLvl(), true);
            pm.addEnchant(Enchantment.FORTUNE, 4, true);
            pm.addEnchant(Enchantment.UNBREAKING, 5, true);
            pick.setItemMeta(pm);
        }
        player.getInventory().addItem(pick);

        ItemStack elytra = new ItemStack(Material.ELYTRA);
        ItemMeta em = elytra.getItemMeta();
        if (em != null) {
            em.displayName(Component.text(spec.elytraName(), accent, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            em.addEnchant(Enchantment.UNBREAKING, 5, true);
            em.addEnchant(Enchantment.MENDING, 1, true);
            elytra.setItemMeta(em);
        }
        player.getInventory().addItem(elytra);

        // 4. Unikalny item seta
        ItemStack unique = new ItemStack(spec.uniqueMat());
        ItemMeta um = unique.getItemMeta();
        if (um != null) {
            um.displayName(Component.text(spec.uniqueName(), accent, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            um.getPersistentDataContainer().set(uniqueTagKey, PersistentDataType.STRING, spec.id());
            um.addEnchant(Enchantment.UNBREAKING, 1, true);
            unique.setItemMeta(um);
        }
        player.getInventory().addItem(unique);
    }

    private ItemStack buildCharacterHead(SetSpec spec) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta != null) {
            TextColor accent = TextColor.fromHexString(spec.hex());
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(spec.skinName()));
            meta.displayName(Component.text(spec.name() + " — Glowka Postaci", accent, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            meta.addEnchant(Enchantment.PROTECTION, spec.protLvl(), true);
            meta.addEnchant(Enchantment.UNBREAKING, 5, true);
            head.setItemMeta(meta);
        }
        return head;
    }

    private ItemStack buildDyedLeather(
            SetSpec spec, Material mat, String label, Color color,
            double armorPoints, EquipmentSlotGroup slotGroup, TextColor accent
    ) {
        ItemStack stack = new ItemStack(mat);
        LeatherArmorMeta meta = (LeatherArmorMeta) stack.getItemMeta();
        if (meta != null) {
            meta.setColor(color);
            meta.displayName(Component.text(label, accent, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text("BrutalBox · Styl RapY (Skorzany Dol)", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("Bonus Seta: " + spec.bonusTitle(), NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false)
            ));
            meta.addEnchant(Enchantment.PROTECTION, spec.protLvl(), true);
            meta.addEnchant(Enchantment.UNBREAKING, 5, true);
            NamespacedKey armorKey = new NamespacedKey(this, spec.id() + "_" + mat.name().toLowerCase());
            meta.addAttributeModifier(
                    Attribute.ARMOR,
                    new AttributeModifier(armorKey, armorPoints, AttributeModifier.Operation.ADD_NUMBER, slotGroup)
            );
            stack.setItemMeta(meta);
        }
        return stack;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        String title = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        if (!title.equals(SHOP_TITLE) && !title.equals(SETS_TITLE)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        int slot = event.getRawSlot();
        if (title.equals(SETS_TITLE)) {
            if (slot == 31) {
                openShopGui(player);
                return;
            }
            int[] displaySlots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23};
            List<SetSpec> list = new ArrayList<>(christmasSets.values());
            for (int i = 0; i < displaySlots.length && i < list.size(); i++) {
                if (displaySlots[i] == slot && player.hasPermission("brutalbox.admin")) {
                    giveCompleteSet(player, list.get(i));
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
                    player.sendMessage(Component.text("Otrzymales kompletny " + list.get(i).name() + "!", NamedTextColor.GREEN));
                    return;
                }
            }
            return;
        }

        int bottomStart = 36 - 9;
        if (slot == 36 - 1) {
            player.closeInventory();
            return;
        }
        if (slot == bottomStart + 3) {
            openSetsGui(player);
            return;
        }

        ShopEntry entry = shopEntries.get(slot);
        if (entry == null) return;

        int multiplier = event.getClick() == ClickType.RIGHT ? 4 : 1;
        int totalPrice = entry.price() * multiplier;
        int totalAmount = Math.min(64, entry.amount() * multiplier);

        if (economy == null || !economy.has(player, totalPrice)) {
            player.sendMessage(Component.text("Brak wystarczajacych srodkow (" + totalPrice + " " + CURRENCY + ").", NamedTextColor.RED));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }

        economy.withdrawPlayer(player, totalPrice);
        if (entry.material() == Material.BUNDLE) {
            player.getInventory().addItem(
                    new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 1),
                    new ItemStack(Material.GOLDEN_APPLE, 4),
                    new ItemStack(Material.ENDER_PEARL, 4),
                    new ItemStack(Material.TOTEM_OF_UNDYING, 1)
            );
        } else {
            ItemStack reward = new ItemStack(entry.material(), totalAmount);
            ItemMeta meta = reward.getItemMeta();
            if (meta != null) {
                meta.displayName(Component.text(entry.name(), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
                reward.setItemMeta(meta);
            }
            player.getInventory().addItem(reward);
        }
        player.sendMessage(Component.text("Kupiono " + totalAmount + "x " + entry.name() + " za " + totalPrice + " " + CURRENCY + ".", NamedTextColor.GREEN));
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
        openShopGui(player);
    }

    @EventHandler
    public void onUniqueInteract(PlayerInteractEvent event) {
        ItemStack hand = event.getItem();
        if (hand == null || !hand.hasItemMeta()) return;
        String id = hand.getItemMeta().getPersistentDataContainer().get(uniqueTagKey, PersistentDataType.STRING);
        if (id == null) return;

        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        long last = abilityCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < 20_000L) {
            long secLeft = Math.max(1, (20_000L - (now - last)) / 1000L);
            player.sendMessage(Component.text("Odnowienie zdolnosci za " + secLeft + "s.", NamedTextColor.RED));
            return;
        }
        abilityCooldowns.put(player.getUniqueId(), now);
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 100, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 80, 1));
        player.playSound(player.getLocation(), Sound.ENTITY_BREEZE_JUMP, 0.9f, 1.2f);
        player.sendMessage(Component.text("Aktywowano umiejetnosc swiatecznego seta (" + id + ")!", NamedTextColor.GOLD));
    }
}
