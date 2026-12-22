package ru.alliancegroup.alliancecore;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class SphereManager implements Listener {
    private final JavaPlugin plugin;
    private final NamespacedKey sphereTypeKey;
    private final NamespacedKey sphereTierKey;
    private final NamespacedKey sphereRuneKey;
    private final NamespacedKey runeItemKey;

    public SphereManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.sphereTypeKey = new NamespacedKey(plugin, "sphere_type");
        this.sphereTierKey = new NamespacedKey(plugin, "sphere_tier");
        this.sphereRuneKey = new NamespacedKey(plugin, "sphere_rune");
        this.runeItemKey = new NamespacedKey(plugin, "rune_item");
    }

    public void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public ItemStack createSphere(String typeName, String tierName) {
        SphereType type = parseSphereType(typeName);
        SphereTier tier = parseTier(tierName);
        return type == null || tier == null ? null : createSphere(type, tier, null);
    }

    public ItemStack createRune(String runeName) {
        RuneType rune = parseRuneType(runeName);
        return rune == null ? null : createRuneItem(rune);
    }

    private ItemStack createSphere(SphereType type, SphereTier tier, RuneType rune) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.setDisplayName(tier.color + "§lСфера " + type.displayName + " §8[" + tier.displayName + "§8]");

        List<String> lore = new ArrayList<>(List.of(
                "§7Уникальный артефакт HolyFake",
                "",
                "§fБонус сферы:",
                type.bonusLore(tier)
        ));
        if (rune != null) {
            lore.add("");
            lore.add("§dРуна: §f" + rune.displayName);
            lore.add(rune.bonusLore);
        }
        lore.add("");
        lore.add("§eПоместите сферу во вторую руку (F)");
        lore.add("§8Бонус действует только в левой руке");
        lore.add("§7Сфера не расходуется");
        lore.add(rune == null ? "§7Руну можно вставить через наковальню" : "§aРуна уже установлена");
        lore.add(tier == SphereTier.LEGEND
                ? "§6Максимальный уровень сферы"
                : "§7Улучшение: две одинаковые сферы в наковальне");
        meta.setLore(lore);

        meta.getPersistentDataContainer().set(sphereTypeKey, PersistentDataType.STRING, type.key);
        meta.getPersistentDataContainer().set(sphereTierKey, PersistentDataType.STRING, tier.key);
        if (rune != null) {
            meta.getPersistentDataContainer().set(sphereRuneKey, PersistentDataType.STRING, rune.key);
        }

        meta.addAttributeModifier(type.attribute, new AttributeModifier(
                new NamespacedKey(plugin, "sphere_" + type.key + "_" + tier.key),
                type.value(tier),
                type.operation,
                EquipmentSlotGroup.OFFHAND
        ));
        if (rune != null) {
            meta.addAttributeModifier(rune.attribute, new AttributeModifier(
                    new NamespacedKey(plugin, "sphere_rune_" + rune.key),
                    rune.value,
                    rune.operation,
                    EquipmentSlotGroup.OFFHAND
            ));
        }
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack createRuneItem(RuneType rune) {
        ItemStack item = new ItemStack(rune.material);
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.setDisplayName("§d§lРуна " + rune.displayName);
        meta.setLore(List.of(
                "§7Магическая руна HolyFake",
                "",
                "§fЭффект:",
                rune.bonusLore,
                "",
                "§eПоложите руну вторым предметом в наковальню",
                "§7Первым предметом должна быть сфера без руны",
                "§7Руна расходуется при установке"
        ));
        meta.getPersistentDataContainer().set(runeItemKey, PersistentDataType.STRING, rune.key);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isSphere(ItemStack item) {
        return readSphere(item) != null;
    }

    private SphereInfo readSphere(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        String rawType = item.getItemMeta().getPersistentDataContainer()
                .get(sphereTypeKey, PersistentDataType.STRING);
        String rawTier = item.getItemMeta().getPersistentDataContainer()
                .get(sphereTierKey, PersistentDataType.STRING);
        String rawRune = item.getItemMeta().getPersistentDataContainer()
                .get(sphereRuneKey, PersistentDataType.STRING);
        SphereType type = parseSphereType(rawType);
        SphereTier tier = parseTier(rawTier);
        RuneType rune = rawRune == null ? null : parseRuneType(rawRune);
        if (type == null || tier == null || (rawRune != null && rune == null)) return null;
        return new SphereInfo(type, tier, rune);
    }

    private RuneType readRune(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        String raw = item.getItemMeta().getPersistentDataContainer()
                .get(runeItemKey, PersistentDataType.STRING);
        return parseRuneType(raw);
    }

    public void openCatalog(Player player) {
        SphereCatalogHolder holder = new SphereCatalogHolder();
        Inventory inventory = Bukkit.createInventory(holder, 27, "§8§lСферы HolyFake");
        holder.inventory = inventory;

        SphereType[] types = SphereType.values();
        int[] slots = {10, 11, 12, 13, 14};
        for (int i = 0; i < types.length; i++) {
            inventory.setItem(slots[i], createSphere(types[i], SphereTier.NORMAL, null));
        }

        ItemStack info = new ItemStack(Material.BOOK);
        ItemMeta meta = info.getItemMeta();
        meta.setDisplayName("§b§lКак работают сферы и руны?");
        meta.setLore(List.of(
                "§7Сфера должна находиться во второй руке (F).",
                "§7Её бонус включается автоматически.",
                "§7Убери сферу — бонус отключится.",
                "",
                "§eУлучшение сферы:",
                "§7Две одинаковые сферы в наковальне.",
                "",
                "§dУстановка руны:",
                "§7Сфера в левый слот, руна в правый.",
                "§7На одной сфере может быть одна руна.",
                "",
                "§7Сферы не расходуются при ношении."
        ));
        info.setItemMeta(meta);
        inventory.setItem(22, info);
        player.openInventory(inventory);
    }

    @EventHandler
    public void onSphereCatalogClick(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof SphereCatalogHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareSphereAnvil(PrepareAnvilEvent event) {
        AnvilInventory inventory = event.getInventory();
        ItemStack first = inventory.getFirstItem();
        ItemStack second = inventory.getSecondItem();

        SphereInfo firstSphere = readSphere(first);
        SphereInfo secondSphere = readSphere(second);
        RuneType secondRune = readRune(second);
        RuneType firstRune = readRune(first);

        if (firstSphere == null && secondSphere == null && secondRune == null && firstRune == null) return;

        if (firstSphere != null && secondRune != null && secondSphere == null) {
            if (firstSphere.rune != null) {
                event.setResult(null);
                event.getView().setRepairCost(0);
                return;
            }
            event.setResult(createSphere(firstSphere.type, firstSphere.tier, secondRune));
            event.getView().setRepairCost(10);
            event.getView().setRepairItemCountCost(1);
            event.getView().setMaximumRepairCost(100);
            return;
        }

        if (firstSphere != null && secondSphere != null) {
            boolean sameSphere = firstSphere.type == secondSphere.type
                    && firstSphere.tier == secondSphere.tier
                    && firstSphere.rune == secondSphere.rune;
            SphereTier next = firstSphere.tier.next();
            if (!sameSphere || next == null) {
                event.setResult(null);
                event.getView().setRepairCost(0);
                return;
            }
            event.setResult(createSphere(firstSphere.type, next, firstSphere.rune));
            event.getView().setRepairCost(firstSphere.tier.upgradeCost);
            event.getView().setRepairItemCountCost(1);
            event.getView().setMaximumRepairCost(100);
            return;
        }

        event.setResult(null);
        event.getView().setRepairCost(0);
    }

    public boolean handleSphereCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("alliancecore.spheres.admin")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }
        if (args.length < 3 || !args[0].equalsIgnoreCase("give")) {
            sender.sendMessage("§e/sphere give <игрок> <health|damage|armor|speed|attack_speed> [normal|epic|legend] [количество]");
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("§cИгрок должен быть онлайн.");
            return true;
        }

        SphereType type = parseSphereType(args[2]);
        SphereTier tier = args.length >= 4 ? parseTier(args[3]) : SphereTier.NORMAL;
        int amount = parseAmount(args, 4, sender);
        if (amount < 1) return true;
        if (type == null || tier == null) {
            sender.sendMessage("§cНеизвестный вид или уровень сферы.");
            return true;
        }

        giveItems(target, createSphere(type, tier, null), amount);
        sender.sendMessage("§aВыдано §f" + amount + " §aпредм. " + tier.color
                + "Сфера " + type.displayName + " §aигроку §f" + target.getName() + "§a.");
        target.sendMessage("§d✦ Сфера получена! Помести её во вторую руку клавишей F.");
        return true;
    }

    public boolean handleRuneCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("alliancecore.spheres.admin")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }
        if (args.length < 3 || !args[0].equalsIgnoreCase("give")) {
            sender.sendMessage("§e/rune give <игрок> <health|damage|armor|speed|attack_speed> [количество]");
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("§cИгрок должен быть онлайн.");
            return true;
        }

        RuneType rune = parseRuneType(args[2]);
        int amount = parseAmount(args, 3, sender);
        if (amount < 1) return true;
        if (rune == null) {
            sender.sendMessage("§cНеизвестный вид руны.");
            return true;
        }

        giveItems(target, createRuneItem(rune), amount);
        sender.sendMessage("§aВыдано §f" + amount + " §aшт. руны " + rune.displayName
                + " §aигроку §f" + target.getName() + "§a.");
        target.sendMessage("§d✦ Ты получил руну " + rune.displayName
                + "§d! Установи её на сферу через наковальню.");
        return true;
    }

    private int parseAmount(String[] args, int index, CommandSender sender) {
        if (args.length <= index) return 1;
        try {
            int amount = Integer.parseInt(args[index]);
            if (amount < 1 || amount > 64) throw new NumberFormatException();
            return amount;
        } catch (NumberFormatException exception) {
            sender.sendMessage("§cКоличество должно быть от 1 до 64.");
            return -1;
        }
    }

    private void giveItems(Player player, ItemStack prototype, int amount) {
        for (int i = 0; i < amount; i++) {
            Map<Integer, ItemStack> leftovers = player.getInventory().addItem(prototype.clone());
            leftovers.values().forEach(stack ->
                    player.getWorld().dropItemNaturally(player.getLocation(), stack));
        }
    }

    private SphereType parseSphereType(String input) {
        if (input == null) return null;
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "health", "heart", "hearts", "здоровье", "сердце", "сердца" -> SphereType.HEALTH;
            case "damage", "strength", "power", "сила", "урон" -> SphereType.DAMAGE;
            case "armor", "armour", "броня", "защита" -> SphereType.ARMOR;
            case "speed", "скорость" -> SphereType.SPEED;
            case "attack_speed", "attackspeed", "скорость_атаки", "атака" -> SphereType.ATTACK_SPEED;
            default -> null;
        };
    }

    private RuneType parseRuneType(String input) {
        if (input == null) return null;
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "health", "heart", "здоровье", "сердце", "жизнь" -> RuneType.HEALTH;
            case "damage", "strength", "сила", "урон" -> RuneType.DAMAGE;
            case "armor", "armour", "броня", "защита" -> RuneType.ARMOR;
            case "speed", "скорость" -> RuneType.SPEED;
            case "attack_speed", "attackspeed", "скорость_атаки", "атака" -> RuneType.ATTACK_SPEED;
            default -> null;
        };
    }

    private SphereTier parseTier(String input) {
        if (input == null) return null;
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "normal", "обычная", "обычн" -> SphereTier.NORMAL;
            case "epic", "эпик", "эпическая" -> SphereTier.EPIC;
            case "legend", "легенда", "легендарная" -> SphereTier.LEGEND;
            default -> null;
        };
    }

    private static final class SphereCatalogHolder implements InventoryHolder {
        private Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final class SphereInfo {
        private final SphereType type;
        private final SphereTier tier;
        private final RuneType rune;

        private SphereInfo(SphereType type, SphereTier tier, RuneType rune) {
            this.type = type;
            this.tier = tier;
            this.rune = rune;
        }
    }

    private enum SphereTier {
        NORMAL("normal", "ОБЫЧНАЯ", "§a", 25),
        EPIC("epic", "ЭПИЧЕСКАЯ", "§5", 50),
        LEGEND("legend", "ЛЕГЕНДАРНАЯ", "§6", 0);

        private final String key;
        private final String displayName;
        private final String color;
        private final int upgradeCost;

        SphereTier(String key, String displayName, String color, int upgradeCost) {
            this.key = key;
            this.displayName = displayName;
            this.color = color;
            this.upgradeCost = upgradeCost;
        }

        private SphereTier next() {
            return switch (this) {
                case NORMAL -> EPIC;
                case EPIC -> LEGEND;
                case LEGEND -> null;
            };
        }
    }

    private enum SphereType {
        HEALTH("health", "Здоровья", Attribute.MAX_HEALTH,
                AttributeModifier.Operation.ADD_NUMBER, new double[]{1.0, 2.0, 3.0}),
        DAMAGE("damage", "Силы", Attribute.ATTACK_DAMAGE,
                AttributeModifier.Operation.ADD_NUMBER, new double[]{1.0, 2.0, 3.0}),
        ARMOR("armor", "Брони", Attribute.ARMOR,
                AttributeModifier.Operation.ADD_NUMBER, new double[]{1.0, 2.0, 3.0}),
        SPEED("speed", "Скорости", Attribute.MOVEMENT_SPEED,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, new double[]{0.10, 0.15, 0.20}),
        ATTACK_SPEED("attack_speed", "Скорости атаки", Attribute.ATTACK_SPEED,
                AttributeModifier.Operation.ADD_NUMBER, new double[]{0.10, 0.20, 0.30});

        private final String key;
        private final String displayName;
        private final Attribute attribute;
        private final AttributeModifier.Operation operation;
        private final double[] values;

        SphereType(String key, String displayName, Attribute attribute,
                   AttributeModifier.Operation operation, double[] values) {
            this.key = key;
            this.displayName = displayName;
            this.attribute = attribute;
            this.operation = operation;
            this.values = values;
        }

        private double value(SphereTier tier) {
            return values[tier.ordinal()];
        }

        private String bonusLore(SphereTier tier) {
            return switch (this) {
                case HEALTH -> "§c+" + (tier.ordinal() + 1) * 0.5 + " сердца к максимуму здоровья";
                case DAMAGE -> "§e+" + (tier.ordinal() + 1) + " к урону";
                case ARMOR -> "§b+" + (tier.ordinal() + 1) + " к броне";
                case SPEED -> "§a+" + (tier.ordinal() == 0 ? 10 : tier.ordinal() == 1 ? 15 : 20) + "% к скорости";
                case ATTACK_SPEED -> "§d+" + (tier.ordinal() + 1) / 10.0 + " к скорости атаки";
            };
        }
    }

    private enum RuneType {
        HEALTH("health", "Жизни", Material.GHAST_TEAR, Attribute.MAX_HEALTH,
                AttributeModifier.Operation.ADD_NUMBER, 2.0, "§c+1 сердце к максимуму здоровья"),
        DAMAGE("damage", "Силы", Material.BLAZE_POWDER, Attribute.ATTACK_DAMAGE,
                AttributeModifier.Operation.ADD_NUMBER, 1.0, "§e+1 к урону"),
        ARMOR("armor", "Защиты", Material.IRON_INGOT, Attribute.ARMOR,
                AttributeModifier.Operation.ADD_NUMBER, 1.0, "§b+1 к броне"),
        SPEED("speed", "Скорости", Material.SUGAR, Attribute.MOVEMENT_SPEED,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, 0.05, "§a+5% к скорости"),
        ATTACK_SPEED("attack_speed", "Быстроты", Material.RABBIT_FOOT, Attribute.ATTACK_SPEED,
                AttributeModifier.Operation.ADD_NUMBER, 0.1, "§d+0.1 к скорости атаки");

        private final String key;
        private final String displayName;
        private final Material material;
        private final Attribute attribute;
        private final AttributeModifier.Operation operation;
        private final double value;
        private final String bonusLore;

        RuneType(String key, String displayName, Material material, Attribute attribute,
                 AttributeModifier.Operation operation, double value, String bonusLore) {
            this.key = key;
            this.displayName = displayName;
            this.material = material;
            this.attribute = attribute;
            this.operation = operation;
            this.value = value;
            this.bonusLore = bonusLore;
        }
    }
}
