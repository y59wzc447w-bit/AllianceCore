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
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;

public final class SphereManager implements Listener {
    private final JavaPlugin plugin;
    private final NamespacedKey typeKey;
    private final NamespacedKey tierKey;

    public SphereManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.typeKey = new NamespacedKey(plugin, "sphere_type");
        this.tierKey = new NamespacedKey(plugin, "sphere_tier");
    }

    public void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public ItemStack createSphere(String typeName, String tierName) {
        SphereType type = parseType(typeName);
        SphereTier tier = parseTier(tierName);
        if (type == null || tier == null) return null;
        return createSphere(type, tier);
    }

    private ItemStack createSphere(SphereType type, SphereTier tier) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.setDisplayName(tier.color + "§lСфера " + type.displayName + " §8[" + tier.displayName + "§8]");
        meta.setLore(List.of(
                "§7Уникальный артефакт HolyFake",
                "",
                "§fБонус:",
                type.bonusLore(tier),
                "",
                "§eПоместите сферу во вторую руку",
                "§8Бонус действует только в левой руке",
                "",
                tier == SphereTier.LEGEND
                        ? "§6Максимальный уровень сферы"
                        : "§7Улучшение: две одинаковые сферы в наковальне",
                "§7Сфера не расходуется"
        ));
        meta.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, type.key);
        meta.getPersistentDataContainer().set(tierKey, PersistentDataType.STRING, tier.key);

        AttributeModifier modifier = new AttributeModifier(
                new NamespacedKey(plugin, "sphere_" + type.key + "_" + tier.key),
                type.value(tier),
                type.operation,
                EquipmentSlotGroup.OFFHAND
        );
        meta.addAttributeModifier(type.attribute, modifier);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isSphere(ItemStack item) {
        return readSphere(item) != null;
    }

    private SphereInfo readSphere(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        String rawType = item.getItemMeta().getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        String rawTier = item.getItemMeta().getPersistentDataContainer().get(tierKey, PersistentDataType.STRING);
        SphereType type = parseType(rawType);
        SphereTier tier = parseTier(rawTier);
        return type == null || tier == null ? null : new SphereInfo(type, tier);
    }

    public void openCatalog(Player player) {
        SphereCatalogHolder holder = new SphereCatalogHolder();
        Inventory inventory = Bukkit.createInventory(holder, 27, "§8§lСферы HolyFake");
        holder.inventory = inventory;

        SphereType[] types = SphereType.values();
        int[] slots = {10, 11, 12, 13, 14};
        for (int i = 0; i < types.length; i++) {
            inventory.setItem(slots[i], createSphere(types[i], SphereTier.NORMAL));
        }

        ItemStack info = new ItemStack(Material.BOOK);
        ItemMeta meta = info.getItemMeta();
        meta.setDisplayName("§b§lКак работают сферы?");
        meta.setLore(List.of(
                "§7Положи сферу во вторую руку (клавиша F).",
                "§7Бонус включится автоматически.",
                "§7Убери сферу — бонус отключится.",
                "",
                "§eДве одинаковые сферы:",
                "§7Обычные → Эпическая: §f50 уровней",
                "§7Эпические → Легендарная: §f60 уровней",
                "",
                "§7Сферы не тратятся."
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
        boolean hasSphere = isSphere(first) || isSphere(second);
        if (!hasSphere) return;

        if (!isSphere(first) || !isSphere(second)) {
            event.setResult(null);
            event.getView().setRepairCost(0);
            return;
        }

        SphereInfo left = readSphere(first);
        SphereInfo right = readSphere(second);
        if (left == null || right == null || left.type != right.type || left.tier != right.tier) {
            event.setResult(null);
            event.getView().setRepairCost(0);
            return;
        }

        SphereTier next = left.tier.next();
        if (next == null) {
            event.setResult(null);
            event.getView().setRepairCost(0);
            return;
        }

        event.setResult(createSphere(left.type, next));
        event.getView().setRepairCost(left.tier.upgradeCost);
        event.getView().setMaximumRepairCost(100);
    }

    public boolean handleCommand(CommandSender sender, String[] args) {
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

        SphereType type = parseType(args[2]);
        SphereTier tier = args.length >= 4 ? parseTier(args[3]) : SphereTier.NORMAL;
        int amount = 1;
        if (args.length >= 5) {
            try {
                amount = Integer.parseInt(args[4]);
            } catch (NumberFormatException exception) {
                sender.sendMessage("§cКоличество должно быть числом от 1 до 64.");
                return true;
            }
        }
        if (type == null || tier == null) {
            sender.sendMessage("§cНеизвестный вид или уровень сферы. Используй /sphere help.");
            return true;
        }
        if (amount < 1 || amount > 64) {
            sender.sendMessage("§cКоличество должно быть от 1 до 64.");
            return true;
        }

        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < amount; i++) items.add(createSphere(type, tier));
        for (ItemStack item : items) {
            Map<Integer, ItemStack> leftovers = target.getInventory().addItem(item);
            leftovers.values().forEach(stack ->
                    target.getWorld().dropItemNaturally(target.getLocation(), stack));
        }

        sender.sendMessage("§aВыдано §f" + amount + " §aпредм. " + tier.color
                + "Сфера " + type.displayName + " §aигроку §f" + target.getName() + "§a.");
        target.sendMessage("§d✦ Ты получил " + tier.color + "Сферу " + type.displayName
                + "§d! Помести её во вторую руку клавишей F.");
        return true;
    }

    public boolean handleAdminHelp(CommandSender sender) {
        if (!sender.hasPermission("alliancecore.spheres.admin")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }
        sender.sendMessage("§e/sphere give <игрок> <health|damage|armor|speed|attack_speed> [normal|epic|legend] [количество]");
        sender.sendMessage("§7Виды: здоровье, сила, броня, скорость, скорость_атаки.");
        return true;
    }

    private SphereType parseType(String input) {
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

    private SphereTier parseTier(String input) {
        if (input == null) return null;
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "normal", "обычная", "обычная", "обычн" -> SphereTier.NORMAL;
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
        private SphereInfo(SphereType type, SphereTier tier) {
            this.type = type;
            this.tier = tier;
        }
    }

    private enum SphereTier {
        NORMAL("normal", "ОБЫЧНАЯ", "§a", 50),
        EPIC("epic", "ЭПИЧЕСКАЯ", "§5", 60),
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
        HEALTH("health", "Здоровья", "§c", Attribute.MAX_HEALTH,
                AttributeModifier.Operation.ADD_NUMBER, new double[]{1.0, 2.0, 3.0}),
        DAMAGE("damage", "Силы", "§e", Attribute.ATTACK_DAMAGE,
                AttributeModifier.Operation.ADD_NUMBER, new double[]{1.0, 2.0, 3.0}),
        ARMOR("armor", "Брони", "§b", Attribute.ARMOR,
                AttributeModifier.Operation.ADD_NUMBER, new double[]{1.0, 2.0, 3.0}),
        SPEED("speed", "Скорости", "§a", Attribute.MOVEMENT_SPEED,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, new double[]{0.10, 0.15, 0.20}),
        ATTACK_SPEED("attack_speed", "Скорости атаки", "§d", Attribute.ATTACK_SPEED,
                AttributeModifier.Operation.ADD_NUMBER, new double[]{0.10, 0.20, 0.30});

        private final String key;
        private final String displayName;
        private final String color;
        private final Attribute attribute;
        private final AttributeModifier.Operation operation;
        private final double[] values;

        SphereType(String key, String displayName, String color, Attribute attribute,
                   AttributeModifier.Operation operation, double[] values) {
            this.key = key;
            this.displayName = displayName;
            this.color = color;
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
}
