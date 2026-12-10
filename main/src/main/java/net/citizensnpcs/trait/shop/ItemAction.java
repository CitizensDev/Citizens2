package net.citizensnpcs.trait.shop;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.Repairable;

import com.google.common.base.Joiner;

import net.citizensnpcs.api.gui.InputMenus;
import net.citizensnpcs.api.gui.InventoryMenuPage;
import net.citizensnpcs.api.gui.InventoryMenuSlot;
import net.citizensnpcs.api.gui.Menu;
import net.citizensnpcs.api.gui.MenuContext;
import net.citizensnpcs.api.persistence.Persist;
import net.citizensnpcs.api.util.Messaging;
import net.citizensnpcs.api.util.SpigotUtil;
import net.citizensnpcs.trait.ShopTrait.NPCShopStorage;
import net.citizensnpcs.util.InventoryMultiplexer;
import net.citizensnpcs.util.NMS;
import net.citizensnpcs.util.Util;
import net.kyori.adventure.platform.bukkit.BukkitComponentSerializer;
import net.kyori.adventure.text.Component;

public class ItemAction extends NPCShopAction {
    @Persist
    public List<ItemStack> items = new ArrayList<>();
    @Persist
    public List<String> metaFilter = new ArrayList<>();
    @Persist
    public boolean requireUndamaged = true;

    public ItemAction() {
    }

    public ItemAction(ItemStack... items) {
        this(Arrays.asList(items));
    }

    public ItemAction(List<ItemStack> items) {
        setItems(items);
    }

    private Boolean canAccept(InventoryMultiplexer im, int repeats) {
        ItemStack[] inventory = im.getInventory();
        int free = 0;
        for (ItemStack stack : inventory) {
            if (stack == null || stack.getType() == Material.AIR) {
                free++;
                continue;
            }
        }
        return free >= items.size() * repeats;
    }

    private int countScaledStacks(double multiplier) {
        int totalStacks = 0;
        for (ItemStack item : items) {
            int scaled = scaleAmount(item.getAmount(), multiplier);
            if (scaled <= 0)
                continue;
            int maxStack = Math.max(1, item.getMaxStackSize());
            int stacks = (scaled + maxStack - 1) / maxStack;
            if (totalStacks > Integer.MAX_VALUE - stacks)
                return Integer.MAX_VALUE;
            totalStacks += stacks;
        }
        return totalStacks;
    }

    private List<ItemStack> createScaledStacks(double multiplier) {
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemStack item : items) {
            int remaining = scaleAmount(item.getAmount(), multiplier);
            if (remaining <= 0)
                continue;
            int maxStack = Math.max(1, item.getMaxStackSize());
            while (remaining > 0) {
                int chunk = Math.min(remaining, maxStack);
                ItemStack copy = item.clone();
                copy.setAmount(chunk);
                stacks.add(copy);
                remaining -= chunk;
            }
        }
        return stacks;
    }

    @Override
    public String describe() {
        return describe(1.0);
    }

    @Override
    public String describe(double multiplier) {
        if (items.size() == 1)
            return stringify(items.get(0), scaleAmount(items.get(0).getAmount(), multiplier));
        String description = items.size() + " items";
        for (int i = 0; i < items.size(); i++) {
            ItemStack item = items.get(i);
            description += "\n" + stringify(item, scaleAmount(item.getAmount(), multiplier));
            if (i == 3) {
                description += "...";
                break;
            }
        }
        return description;
    }

    @Override
    public int getMaxRepeats(Entity entity, InventoryMultiplexer im) {
        return getMaxRepeats(entity, im, 1.0);
    }

    @Override
    public int getMaxRepeats(Entity entity, InventoryMultiplexer im, double multiplier) {
        ItemStack[] inventory = im.getInventory();
        int[] req = new int[items.size()];
        boolean hasPositiveCost = false;
        for (int j = 0; j < items.size(); j++) {
            req[j] = scaleAmount(items.get(j).getAmount(), multiplier);
            if (req[j] > 0) {
                hasPositiveCost = true;
            }
        }
        if (!hasPositiveCost)
            return -1;

        int[] has = new int[items.size()];
        for (int i = 0; i < inventory.length; i++) {
            ItemStack toMatch = inventory[i];
            if (toMatch == null || toMatch.getType() == Material.AIR || tooDamaged(toMatch))
                continue;

            for (int j = 0; j < items.size(); j++) {
                if (req[j] <= 0 || !matches(items.get(j), toMatch))
                    continue;
                has[j] += toMatch.getAmount();
                break;
            }
        }
        int minRepeats = Integer.MAX_VALUE;
        for (int j = 0; j < req.length; j++) {
            if (req[j] <= 0)
                continue;
            minRepeats = Math.min(minRepeats, has[j] / req[j]);
        }
        return minRepeats == Integer.MAX_VALUE ? 0 : minRepeats;
    }

    private void giveItems(ItemStack[] inventory, int repeats) {
        giveItems(inventory, repeats, 1.0);
    }

    private void giveItems(ItemStack[] inventory, int repeats, double multiplier) {
        for (int i = 0; i < repeats; i++) {
            List<ItemStack> toAdd = createScaledStacks(multiplier);
            for (int j = 0; j < inventory.length; j++) {
                if (toAdd.isEmpty())
                    return;
                if (inventory[j] == null)
                    continue;
                ItemStack last = toAdd.get(toAdd.size() - 1);
                if (!inventory[j].isSimilar(last) || inventory[j].getAmount() >= inventory[j].getMaxStackSize())
                    continue;
                int diff = inventory[j].getMaxStackSize() - inventory[j].getAmount();
                if (diff >= last.getAmount()) {
                    inventory[j].setAmount(inventory[j].getAmount() + last.getAmount());
                    toAdd.remove(toAdd.size() - 1);
                } else {
                    inventory[j].setAmount(inventory[j].getAmount() + diff);
                    last.setAmount(last.getAmount() - diff);
                }
            }
            for (int j = 0; j < inventory.length; j++) {
                if (toAdd.isEmpty())
                    break;
                if (inventory[j] == null || inventory[j].getType() == Material.AIR) {
                    inventory[j] = toAdd.remove(toAdd.size() - 1);
                }
            }
        }
    }

    @Override
    public Transaction grant(NPCShopStorage storage, Entity entity, InventoryMultiplexer im, int repeats) {
        return Transaction.create(() -> (storage.isUnlimited() || takeItems(storage.getInventory(), repeats, false))
                && canAccept(im, repeats), () -> {
                    storage.transact(inventory -> takeItems(inventory, repeats, true));
                    im.transact(inventory -> giveItems(inventory, repeats));
                }, () -> {
                    storage.transact(inventory -> giveItems(inventory, repeats), items.size() * repeats);
                    im.transact(inventory -> takeItems(inventory, repeats, true));
                });
    }

    private boolean matches(ItemStack a, ItemStack b) {
        if (metaFilter.size() > 0) {
            // work around a Vanilla/Spigot bug: display name can be a Component with single string element or a
            // Component with sibling text. even if the content is the same, isSimilar will treat these as separate.
            // to fix this, go through a normalisation step. XXX: assumes that b is the Minecraft supplied item stack
            // and a has already been normalised.
            b.setItemMeta(b.getItemMeta());
        }
        if (Messaging.isDebugging()) {
            Messaging.debug("Shop filter: comparing " + a + " to " + b + " (" + metaFilter + ") " + a.isSimilar(b));
        }
        if (a.getType() != b.getType() || metaFilter.size() > 0 && !metaMatches(a, b, metaFilter))
            return false;

        if (metaFilter.size() == 0) {
            // remove common footgun - repair_cost is often added but minecraft ignores it in similarity comparisons
            if (!requireUndamaged && a.getItemMeta() instanceof Repairable && b.getItemMeta() instanceof Repairable) {
                a = a.clone();
                b = b.clone();

                ItemMeta meta = a.getItemMeta();
                ((Repairable) meta).setRepairCost(0);
                a.setItemMeta(meta);

                meta = b.getItemMeta();
                ((Repairable) meta).setRepairCost(0);
                b.setItemMeta(meta);
            }
            if (!a.isSimilar(b))
                return false;
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private boolean metaMatches(ItemStack needle, ItemStack haystack, List<String> meta) {
        Map<String, Object> source = NMS.getComponentMap(needle);
        Map<String, Object> compare = NMS.getComponentMap(haystack);
        for (String nbt : meta) {
            String[] parts = nbt.split("\\.");
            Object acc = source;
            Object cmp = compare;
            for (int i = 0; i < parts.length; i++) {
                if (acc == null || cmp == null)
                    return false;
                if (i < parts.length - 1 && !(acc instanceof Map))
                    return false;
                if (i < parts.length - 1 && !(cmp instanceof Map))
                    return false;
                Map<String, Object> nextAcc = (Map<String, Object>) acc;
                Map<String, Object> nextCmp = (Map<String, Object>) cmp;
                if (!nextAcc.containsKey(parts[i])) {
                    Messaging.warn("Probable error in shop filter: source item does not contain requested meta "
                            + metaFilter + " actual meta is: " + source);
                    return false;
                }
                if (!nextCmp.containsKey(parts[i]))
                    return false;
                acc = nextAcc.get(parts[i]);
                cmp = nextCmp.get(parts[i]);
                if (i == parts.length - 1 && !acc.equals(cmp))
                    return false;
            }
        }
        return true;
    }

    private void setItems(List<ItemStack> items) {
        this.items = items;
        if (metaFilter.size() == 0)
            return;
        for (ItemStack item : items) {
            metaMatches(item, item, metaFilter);
        }
    }

    private String stringify(ItemStack item, int amount) {
        if (SUPPORT_TRANSLATABLE) {
            try {
                return BukkitComponentSerializer.legacy().serialize(Component.text(amount + " ")
                        .append(Component.translatable().key(item.getTranslationKey())));
            } catch (NullPointerException ex) {
            }
        }
        return amount + " " + Util.prettyEnum(item.getType());
    }

    @Override
    public Transaction take(NPCShopStorage storage, Entity entity, InventoryMultiplexer im, int repeats) {
        return take(storage, entity, im, repeats, 1.0);
    }

    @Override
    public Transaction take(NPCShopStorage storage, Entity entity, InventoryMultiplexer im, int repeats,
            double multiplier) {
        int scaledStacks = countScaledStacks(multiplier);
        if (scaledStacks == 0)
            return Transaction.success();
        long totalStacks = (long) scaledStacks * repeats;
        if (totalStacks > Integer.MAX_VALUE)
            return Transaction.fail();
        int stacksNeeded = (int) totalStacks;
        return Transaction.create(() -> (storage.isUnlimited() || storage.canAdd(stacksNeeded))
                && takeItems(im.getInventory(), repeats, false, multiplier), () -> {
                    storage.transact(inventory -> giveItems(inventory, repeats, multiplier), stacksNeeded);
                    im.transact(inventory -> takeItems(inventory, repeats, true, multiplier));
                }, () -> {
                    storage.transact(inventory -> takeItems(inventory, repeats, true, multiplier));
                    im.transact(inventory -> giveItems(inventory, repeats, multiplier));
                });
    }

    private boolean takeItems(ItemStack[] contents, int repeats, boolean modify) {
        return takeItems(contents, repeats, modify, 1.0);
    }

    private boolean takeItems(ItemStack[] contents, int repeats, boolean modify, double multiplier) {
        int[] req = new int[items.size()];
        for (int j = 0; j < items.size(); j++) {
            int unit = scaleAmount(items.get(j).getAmount(), multiplier);
            long total = (long) unit * repeats;
            if (total > Integer.MAX_VALUE)
                return false;
            req[j] = (int) total;
        }
        for (int i = 0; i < contents.length; i++) {
            ItemStack toMatch = contents[i];
            if (toMatch == null || toMatch.getType() == Material.AIR || tooDamaged(toMatch))
                continue;

            toMatch = toMatch.clone();
            for (int j = 0; j < items.size(); j++) {
                if (toMatch == null)
                    break;

                ItemStack item = items.get(j);
                if (req[j] <= 0 || !matches(item, toMatch))
                    continue;

                int remaining = req[j];
                int taken = toMatch.getAmount() > remaining ? remaining : toMatch.getAmount();

                if (toMatch.getAmount() == taken) {
                    toMatch = null;
                } else {
                    toMatch.setAmount(toMatch.getAmount() - taken);
                }
                if (modify) {
                    if (toMatch == null) {
                        contents[i] = null;
                    } else {
                        contents[i] = toMatch.clone();
                    }
                }
                req[j] = remaining - taken;
            }
        }
        for (int remaining : req) {
            if (remaining > 0)
                return false;
        }
        return true;
    }

    /**
     * Scales an item stack cost amount by the given multiplier, preserving a minimum of {@code 1} for positive base
     * amounts and positive multipliers.
     *
     * @param baseAmount
     *            the base item amount
     * @param multiplier
     *            the trade cost multiplier
     * @return the scaled item count, clamped to {@link Integer#MAX_VALUE}
     */
    public static int scaleAmount(int baseAmount, double multiplier) {
        if (baseAmount <= 0 || multiplier == 0)
            return 0;
        if (!Double.isFinite(multiplier) || multiplier < 0)
            return baseAmount;
        if (multiplier == 1.0)
            return baseAmount;
        double scaled = baseAmount * multiplier;
        if (!Double.isFinite(scaled) || scaled >= Integer.MAX_VALUE)
            return Integer.MAX_VALUE;
        return Math.max(1, (int) Math.round(scaled));
    }

    private boolean tooDamaged(ItemStack toMatch) {
        if (!requireUndamaged)
            return false;

        if (SpigotUtil.isUsing1_13API())
            return toMatch.getItemMeta() instanceof Damageable && ((Damageable) toMatch.getItemMeta()).getDamage() != 0;

        return toMatch.getType().getMaxDurability() != 0 && toMatch.getDurability() != 0;
    }

    @Menu(title = "Item editor", dimensions = { 4, 9 })
    public static class ItemActionEditor extends InventoryMenuPage {
        private ItemAction base;
        private Consumer<NPCShopAction> callback;
        private MenuContext ctx;

        public ItemActionEditor() {
        }

        public ItemActionEditor(ItemAction base, Consumer<NPCShopAction> callback) {
            this.base = base;
            this.callback = callback;
        }

        @Override
        public void initialise(MenuContext ctx) {
            this.ctx = ctx;
            for (int i = 0; i < 3 * 9; i++) {
                InventoryMenuSlot slot = ctx.getSlot(i);
                slot.clear();
                if (i < base.items.size()) {
                    slot.setItemStack(base.items.get(i).clone());
                }
                slot.setClickHandler(event -> {
                    event.setCurrentItem(event.getCursorNonNull());
                    event.setCancelled(true);
                });
            }
            ctx.getSlot(3 * 9 + 1).setItemStack(new ItemStack(Material.ANVIL), "Must have no damage",
                    base.requireUndamaged ? ChatColor.GREEN + "On" : ChatColor.RED + "Off");
            ctx.getSlot(3 * 9 + 1)
                    .addClickHandler(InputMenus.toggler(res -> base.requireUndamaged = res, base.requireUndamaged));
            ctx.getSlot(3 * 9 + 2).setItemStack(new ItemStack(Material.BOOK), "Component comparison filter",
                    Joiner.on("\n").join(base.metaFilter));
            ctx.getSlot(3 * 9 + 2)
                    .addClickHandler(event -> ctx.getMenu()
                            .transition(InputMenus.stringSetter(() -> Joiner.on(',').join(base.metaFilter),
                                    res -> base.metaFilter = res == null ? null : Arrays.asList(res.split(",")))));
        }

        @Override
        public void onClose(HumanEntity player) {
            List<ItemStack> items = new ArrayList<>();
            for (int i = 0; i < 3 * 9; i++) {
                if (ctx.getSlot(i).getCurrentItem() != null) {
                    items.add(ctx.getSlot(i).getCurrentItem().clone());
                }
            }
            base.setItems(items);
            callback.accept(items.isEmpty() ? null : base);
        }
    }

    public static class ItemActionGUI implements GUI {
        @Override
        public boolean canUse(HumanEntity entity) {
            return entity.hasPermission("citizens.npc.shop.editor.actions.edit-item");
        }

        @Override
        public InventoryMenuPage createEditor(NPCShopAction previous, Consumer<NPCShopAction> callback) {
            return new ItemActionEditor(previous == null ? new ItemAction() : (ItemAction) previous, callback);
        }

        @Override
        public ItemStack createMenuItem(NPCShopAction previous) {
            String description = null;
            if (previous != null) {
                ItemAction old = (ItemAction) previous;
                description = old.describe();
            }
            return Util.createItem(Material.CHEST, "Item", description);
        }

        @Override
        public boolean manages(NPCShopAction action) {
            return action instanceof ItemAction;
        }
    }

    private static boolean SUPPORT_TRANSLATABLE = true;

    static {
        try {
            Class.forName("org.bukkit.Translatable");
        } catch (ClassNotFoundException e) {
            SUPPORT_TRANSLATABLE = false;
        }
    }
}