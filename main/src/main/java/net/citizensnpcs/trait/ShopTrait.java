package net.citizensnpcs.trait;

import java.lang.invoke.MethodHandle;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.InventoryType.SlotType;
import org.bukkit.event.inventory.TradeSelectEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.ItemMeta;

import com.google.common.base.Joiner;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import com.google.common.primitives.Doubles;
import com.google.common.primitives.Ints;

import net.citizensnpcs.Settings.Setting;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.command.CommandMessages;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import net.citizensnpcs.api.expr.CompiledExpression;
import net.citizensnpcs.api.expr.ExpressionEngine.ExpressionCompileException;
import net.citizensnpcs.api.expr.ExpressionRegistry;
import net.citizensnpcs.api.expr.ExpressionScope;
import net.citizensnpcs.api.gui.CitizensInventoryClickEvent;
import net.citizensnpcs.api.gui.ClickHandler;
import net.citizensnpcs.api.gui.InputMenus;
import net.citizensnpcs.api.gui.InputMenus.Choice;
import net.citizensnpcs.api.gui.InventoryMenu;
import net.citizensnpcs.api.gui.InventoryMenuPage;
import net.citizensnpcs.api.gui.InventoryMenuPattern;
import net.citizensnpcs.api.gui.InventoryMenuSlot;
import net.citizensnpcs.api.gui.Menu;
import net.citizensnpcs.api.gui.MenuContext;
import net.citizensnpcs.api.gui.MenuPattern;
import net.citizensnpcs.api.gui.MenuSlot;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.persistence.Persist;
import net.citizensnpcs.api.trait.Trait;
import net.citizensnpcs.api.trait.TraitEventHandler;
import net.citizensnpcs.api.trait.TraitName;
import net.citizensnpcs.api.trait.trait.Owner;
import net.citizensnpcs.api.util.Messaging;
import net.citizensnpcs.api.util.Placeholders;
import net.citizensnpcs.trait.shop.CommandAction;
import net.citizensnpcs.trait.shop.CommandAction.CommandActionGUI;
import net.citizensnpcs.trait.shop.ConditionAction;
import net.citizensnpcs.trait.shop.ConditionAction.ConditionActionGUI;
import net.citizensnpcs.trait.shop.ExperienceAction;
import net.citizensnpcs.trait.shop.ExperienceAction.ExperienceActionGUI;
import net.citizensnpcs.trait.shop.ItemAction;
import net.citizensnpcs.trait.shop.ItemAction.ItemActionGUI;
import net.citizensnpcs.trait.shop.MoneyAction;
import net.citizensnpcs.trait.shop.MoneyAction.MoneyActionGUI;
import net.citizensnpcs.trait.shop.NPCShopAction;
import net.citizensnpcs.trait.shop.NPCShopAction.GUI;
import net.citizensnpcs.trait.shop.NPCShopAction.Transaction;
import net.citizensnpcs.trait.shop.OpenShopAction;
import net.citizensnpcs.trait.shop.OpenShopAction.OpenShopActionGUI;
import net.citizensnpcs.trait.shop.PermissionAction;
import net.citizensnpcs.trait.shop.PermissionAction.PermissionActionGUI;
import net.citizensnpcs.trait.shop.StoredShops;
import net.citizensnpcs.util.InventoryMultiplexer;
import net.citizensnpcs.util.NMS;
import net.citizensnpcs.util.Util;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;

/**
 * Shop trait for NPC GUI shops.
 */
@TraitName("shop")
public class ShopTrait extends Trait {
    @Persist
    private String rightClickShop;
    private StoredShops shops;
    @Persist(reify = true)
    private final NPCShopStorage storage = new NPCShopStorage();

    public ShopTrait() {
        super("shop");
    }

    public ShopTrait(StoredShops shops) {
        this();
        this.shops = shops;
    }

    public NPCShop getDefaultShop() {
        return shops.npcShops.computeIfAbsent(npc.getUniqueId().toString(), NPCShop::new);
    }

    public NPCShop getShop(String name) {
        return shops.globalShops.computeIfAbsent(name, NPCShop::new);
    }

    @Override
    public void onRemove() {
        shops.deleteShop(getDefaultShop());
    }

    @TraitEventHandler
    public void onRightClick(NPCRightClickEvent event) {
        if (rightClickShop == null || rightClickShop.isEmpty())
            return;
        Player player = event.getClicker();
        event.setDelayedCancellation(true);

        String globalViewPermission = Setting.SHOP_GLOBAL_VIEW_PERMISSION.asString();
        if (!globalViewPermission.isEmpty() && !player.hasPermission(globalViewPermission))
            return;

        NPCShop shop = shops.globalShops.getOrDefault(rightClickShop, getDefaultShop());
        shop.display(storage, player);
    }

    public void setDefaultShop(NPCShop shop) {
        shops.npcShops.put(npc.getUniqueId().toString(), shop);
    }

    public static class NPCShop {
        @Persist
        private double multiplier = 1.0;
        @Persist
        private String multiplierExpression;
        @Persist(value = "")
        private String name;
        @Persist(reify = true)
        private final List<NPCShopPage> pages = new ArrayList<>();
        @Persist(reify = true)
        NPCShopStorage storage = new NPCShopStorage();
        @Persist
        private String title;
        @Persist
        private ShopType type = ShopType.DEFAULT;
        @Persist
        private String viewPermission;

        private NPCShop() {
        }

        public NPCShop(String name) {
            this.name = name;
        }

        public boolean canEdit(NPC npc, CommandSender sender) {
            return sender.hasPermission("citizens.admin") || sender.hasPermission("citizens.npc.shop.edit")
                    || sender.hasPermission("citizens.npc.shop.edit." + getName())
                    || (npc != null && npc.getOrAddTrait(Owner.class).isOwnedBy(sender));
        }

        public boolean canView(Player sender) {
            if (viewPermission != null && !sender.hasPermission(viewPermission))
                return false;
            return Setting.SHOP_GLOBAL_VIEW_PERMISSION.asString().isEmpty()
                    || sender.hasPermission(Setting.SHOP_GLOBAL_VIEW_PERMISSION.asString());
        }

        public void display(NPCShopStorage storage, Player sender) {
            if (!canView(sender))
                return;

            if (pages.size() == 0) {
                Messaging.sendError(sender, "Empty shop");
                return;
            }
            if (type == ShopType.TRADER) {
                CitizensAPI.registerEvents(new NPCTraderShopViewer(this, storage, sender));
            } else {
                InventoryMenu.createSelfRegistered(new NPCShopViewer(this, storage, sender)).present(sender);
            }
        }

        public void display(Player sender) {
            display(storage, sender);
        }

        public void displayEditor(ShopTrait trait, Player sender) {
            InventoryMenu.createSelfRegistered(new NPCShopSettings(trait, this)).present(sender);
        }

        /**
         * Resolves the effective trade cost multiplier for the given player, combining the shop's base multiplier and
         * optional dynamic expression.
         *
         * @param player
         *            the player viewing or purchasing from the shop, or {@code null}
         * @return the effective non-negative multiplier
         */
        public double getEffectiveMultiplier(Player player) {
            double base = getMultiplier();
            if (multiplierExpression == null || multiplierExpression.isEmpty() || player == null)
                return base;
            return sanitizeMultiplier(base * evaluateMultiplierExpression(multiplierExpression, player));
        }

        /**
         * Returns the shop's base trade cost multiplier (defaults to {@code 1.0}).
         *
         * @return the non-negative trade cost multiplier
         */
        public double getMultiplier() {
            return sanitizeMultiplier(multiplier);
        }

        /**
         * Returns the optional placeholder or expression string used to dynamically scale trade costs for this shop.
         *
         * @return the multiplier expression, or {@code null} if unset
         */
        public String getMultiplierExpression() {
            return multiplierExpression;
        }

        public String getName() {
            return name == null ? "" : name;
        }

        public Optional<NPC> getNPC() {
            if (name.contains("-")) {
                try {
                    UUID uuid = UUID.fromString(name);
                    return Optional.ofNullable(CitizensAPI.getNPCRegistry().getByUniqueIdGlobal(uuid));
                } catch (IllegalArgumentException e) {
                }
            }
            return Optional.empty();
        }

        public NPCShopPage getOrCreatePage(int page) {
            while (pages.size() <= page) {
                pages.add(new NPCShopPage(page));
            }
            return pages.get(page);
        }

        public List<NPCShopPage> getPages() {
            return pages;
        }

        public String getRequiredPermission() {
            return viewPermission;
        }

        public ShopType getShopType() {
            return type == null ? type = ShopType.DEFAULT : type;
        }

        public String getTitle() {
            return title == null ? "" : title;
        }

        public void removePage(int index) {
            for (int i = 0; i < pages.size(); i++) {
                if (pages.get(i).index == index) {
                    pages.remove(i--);
                    index = -1;
                } else if (index == -1) {
                    pages.get(i).index--;
                }
            }
        }

        /**
         * Sets the shop's base trade cost multiplier.
         *
         * @param multiplier
         *            a finite non-negative multiplier (e.g. {@code 0.8} for 20% off, {@code 1.5} for +50%)
         * @throws IllegalArgumentException
         *             if {@code multiplier} is negative, {@code NaN}, or infinite
         */
        public void setMultiplier(double multiplier) {
            if (!Double.isFinite(multiplier) || multiplier < 0)
                throw new IllegalArgumentException("Multiplier must be a finite non-negative number");
            this.multiplier = multiplier;
        }

        /**
         * Sets an optional placeholder or expression evaluated per player to dynamically scale trade costs. Pass
         * {@code null} or a blank string to clear.
         *
         * @param expression
         *            the expression or placeholder string, or {@code null} to clear
         */
        public void setMultiplierExpression(String expression) {
            this.multiplierExpression = expression == null || expression.trim().isEmpty() ? null : expression.trim();
        }

        public void setPermission(String permission) {
            viewPermission = permission;
            if (viewPermission != null && viewPermission.isEmpty()) {
                viewPermission = null;
            }
        }

        public void setShopType(ShopType type) {
            this.type = type;
        }

        public void setTitle(String title) {
            this.title = title;
        }
    }

    @Menu(title = "NPC Shop Contents Editor", type = InventoryType.CHEST, dimensions = { 5, 9 })
    public static class NPCShopContentsEditor extends InventoryMenuPage {
        private NPCShopItem copying;
        private MenuContext ctx;
        private int page = 0;
        private final NPCShop shop;

        public NPCShopContentsEditor(NPCShop shop) {
            this.shop = shop;
        }

        public void changePage(int newPage) {
            page = newPage;
            ctx.setTitle("NPC Shop Contents Editor (" + (newPage + 1) + "/" + (shop.pages.size() + 1) + ")");
            NPCShopPage shopPage = shop.getOrCreatePage(page);
            for (int i = 0; i < ctx.getInventory().getSize(); i++) {
                InventoryMenuSlot slot = ctx.getSlot(i);
                slot.clear();

                if (shopPage.getItem(i) != null) {
                    slot.setItemStack(shopPage.getItem(i).getDisplayItem(null));
                }
                int idx = i;
                slot.setClickHandler(evt -> {
                    NPCShopItem display = shopPage.getItem(idx);
                    if (display != null && evt.isShiftClick() && evt.getCursorNonNull().getType() == Material.AIR
                            && display.display != null) {
                        copying = display.clone();
                        if (!evt.isRightClick()) {
                            shopPage.setItem(idx, null);
                            slot.setItemStack(null);
                        }
                        evt.getView().setCursor(display.getDisplayItem(null));
                        evt.setCancelled(true);
                        return;
                    }
                    if (display == null) {
                        if (copying != null && evt.getCursorNonNull().getType() != Material.AIR
                                && evt.getCursorNonNull().equals(copying.getDisplayItem(null))) {
                            shopPage.setItem(idx, copying);
                            slot.setItemStack(copying.getDisplayItem(null));
                            copying = null;
                            return;
                        }
                        display = new NPCShopItem();
                        if (evt.getCursor() != null) {
                            display.setDisplayItem(evt.getCursor());
                        }
                    }
                    ctx.clearSlots();
                    ctx.getMenu().transition(new NPCShopItemEditor(display, modified -> {
                        if (modified == null) {
                            shopPage.removeItem(idx);
                        } else {
                            shopPage.setItem(idx, modified);
                        }
                    }));
                });
            }
            InventoryMenuSlot prev = ctx.getSlot(shop.getShopType().prevSlotIndex);
            InventoryMenuSlot edit = ctx.getSlot(shop.getShopType().editSlotIndex);
            InventoryMenuSlot next = ctx.getSlot(shop.getShopType().nextSlotIndex);
            if (page > 0) {
                prev.setItemStack(shopPage.getNextPageItem(null, shop.getShopType().prevSlotIndex),
                        "Previous page (" + newPage + ")");
                Consumer<CitizensInventoryClickEvent> prevItemEditor = prev.getClickHandlers().get(0);
                prev.setClickHandler(evt -> {
                    if (evt.isShiftClick()) {
                        prevItemEditor.accept(evt);
                        return;
                    }
                    evt.setCancelled(true);
                    changePage(page - 1);
                });
            }
            next.setItemStack(shopPage.getNextPageItem(null, shop.getShopType().nextSlotIndex),
                    page + 1 >= shop.pages.size() ? "New page" : "Next page (" + (newPage + 1) + ")");
            Consumer<CitizensInventoryClickEvent> nextItemEditor = next.getClickHandlers().get(0);
            next.setClickHandler(evt -> {
                if (evt.isShiftClick()) {
                    nextItemEditor.accept(evt);
                    return;
                }
                evt.setCancelled(true);
                changePage(page + 1);
            });

            Consumer<CitizensInventoryClickEvent> editPageItem = edit.getClickHandlers().get(0);
            edit.setItemStack(new ItemStack(Material.BOOK), "Edit page");
            edit.setClickHandler(evt -> {
                if (evt.isShiftClick()) {
                    editPageItem.accept(evt);
                    return;
                }
                ctx.getMenu().transition(new NPCShopPageSettings(shop.getOrCreatePage(page)));
            });
        }

        @Override
        public Inventory createInventory(String title) {
            return Bukkit.createInventory(null, shop.getShopType().inventorySize, "NPC Shop Contents Editor");
        }

        @Override
        public void initialise(MenuContext ctx) {
            this.ctx = ctx;
            if (ctx.data().containsKey("removePage")) {
                int index = (int) ctx.data().remove("removePage");
                shop.removePage(index);
                page = Math.max(page - 1, 0);
            }
            changePage(page);
        }
    }

    public static class NPCShopItem implements Cloneable {
        @Persist
        private String alreadyPurchasedMessage;
        @Persist
        private String clickToConfirmMessage;
        @Persist
        private List<NPCShopAction> cost = new ArrayList<>();
        @Persist
        private String costMessage;
        private List<String> defaultLore = ImmutableList.of();
        private String defaultName;
        @Persist
        private ItemStack display;
        @Persist
        private int globalTimesPurchasable;
        @Persist
        private String isClickableExpression;
        @Persist
        private String isVisibleExpression;
        @Persist
        private boolean maxRepeatsOnShiftClick;
        @Persist
        private Double multiplier;
        @Persist
        private String multiplierExpression;
        @Persist
        private int npurchases;
        @Persist(keyType = UUID.class)
        private final Map<UUID, Integer> purchases = new HashMap<>();
        @Persist
        private List<NPCShopAction> result = new ArrayList<>();
        @Persist
        private String resultMessage;
        @Persist
        private int timesPurchasable;

        public NPCShopItem() {
            ConfigurationSection defaultSettings = Setting.SHOP_DEFAULT_ITEM_SETTINGS.asSection();
            alreadyPurchasedMessage = !defaultSettings.getString("already-purchased-message", "").isEmpty()
                    ? Messaging.parseComponents(defaultSettings.getString("already-purchased-message"))
                    : null;
            clickToConfirmMessage = !defaultSettings.getString("click-to-confirm-message", "").isEmpty()
                    ? Messaging.parseComponents(defaultSettings.getString("click-to-confirm-message", ""))
                    : null;
            costMessage = !defaultSettings.getString("cost-message", "").isEmpty()
                    ? Messaging.parseComponents(defaultSettings.getString("cost-message"))
                    : null;
            resultMessage = !defaultSettings.getString("result-message", "").isEmpty()
                    ? Messaging.parseComponents(defaultSettings.getString("result-message"))
                    : null;
            maxRepeatsOnShiftClick = defaultSettings.getBoolean("max-repeats-on-shift-click", false);
            timesPurchasable = defaultSettings.getInt("times-purchasable", 0);
            globalTimesPurchasable = defaultSettings.getInt("global-times-purchasable", 0);
            if (!defaultSettings.getString("lore", "").isEmpty()) {
                defaultLore = Messaging.parseComponentsList(defaultSettings.getString("lore"));
            }
            if (!defaultSettings.getString("name", "").isEmpty()) {
                defaultName = Messaging.parseComponents(defaultSettings.getString(""));
            }
        }

        private List<Transaction> apply(List<NPCShopAction> actions, Function<NPCShopAction, Transaction> func) {
            List<Transaction> pending = new ArrayList<>();
            for (NPCShopAction action : actions) {
                Transaction take = func.apply(action);
                if (!take.isPossible()) {
                    pending.forEach(Transaction::rollback);
                    return null;
                } else {
                    take.run();
                    pending.add(take);
                }
            }
            return pending;
        }

        private void changeAction(List<NPCShopAction> source, Function<NPCShopAction, Boolean> filter,
                NPCShopAction delta) {
            for (int i = 0; i < source.size(); i++) {
                if (filter.apply(source.get(i))) {
                    if (delta == null) {
                        source.remove(i);
                    } else {
                        source.set(i, delta);
                    }
                    return;
                }
            }
            if (delta != null) {
                source.add(delta);
            }
        }

        private void changeCost(Function<NPCShopAction, Boolean> filter, NPCShopAction cost) {
            changeAction(this.cost, filter, cost);
        }

        private void changeResult(Function<NPCShopAction, Boolean> filter, NPCShopAction result) {
            changeAction(this.result, filter, result);
        }

        @Override
        public NPCShopItem clone() {
            try {
                NPCShopItem dup = (NPCShopItem) super.clone();
                dup.cost = new ArrayList<>();
                for (NPCShopAction src : cost) {
                    dup.cost.add(src.clone());
                }
                dup.result = new ArrayList<>();
                for (NPCShopAction src : result) {
                    dup.result.add(src.clone());
                }
                return dup;
            } catch (CloneNotSupportedException e) {
                throw new Error(e);
            }
        }

        public List<NPCShopAction> getCost() {
            return cost;
        }

        public ItemStack getDisplayItem(Player player) {
            return getDisplayItem(null, player);
        }

        /**
         * Builds the display {@link ItemStack} for this shop item with placeholders and scaled cost descriptions
         * evaluated in the context of the given shop and player.
         *
         * @param shop
         *            the owning shop used for inherited multipliers, or {@code null}
         * @param player
         *            the viewing player, or {@code null}
         * @return the rendered display item, or {@code null} if hidden or unset
         */
        public ItemStack getDisplayItem(NPCShop shop, Player player) {
            if (display == null)
                return null;
            if (isVisibleExpression != null) {
                try {
                    CompiledExpression expr = CitizensAPI.getExpressionRegistry().compile(isVisibleExpression);
                    ExpressionScope scope = ExpressionScope.create(player);
                    if (!expr.evaluateAsBoolean(scope))
                        return null;
                } catch (ExpressionCompileException e) {
                    e.printStackTrace();
                }
            }
            double effectiveMultiplier = getEffectiveMultiplier(shop, player);
            ItemStack stack = display.clone();
            ItemMeta meta = stack.getItemMeta();
            if (meta.hasDisplayName()) {
                String name = meta.getDisplayName();
                String replaced = placeholders(name, player, effectiveMultiplier);
                if (!replaced.equals(name)) {
                    meta.setDisplayName(replaced);
                }
            }
            if (Setting.SHOP_USE_DEFAULT_DESCRIPTION.asBoolean() && !meta.hasLore()) {
                List<String> lore = new ArrayList<>();
                cost.forEach(c -> lore.add(c.describe(effectiveMultiplier)));
                result.forEach(r -> {
                    if (!(r instanceof CommandAction)) {
                        lore.add(r.describe());
                    }
                });

                if (timesPurchasable > 0) {
                    lore.add("Times purchasable: " + timesPurchasable);
                }
                meta.setLore(lore);
            }
            if (meta.hasLore()) {
                List<String> lore = meta.getLore();
                List<String> replaced = Lists.transform(lore, line -> placeholders(line, player, effectiveMultiplier));
                if (!replaced.equals(lore)) {
                    meta.setLore(replaced);
                }
            }
            stack.setItemMeta(meta);
            return stack;
        }

        /**
         * Resolves the effective trade cost multiplier for this item, using item-level overrides when present and
         * falling back to the owning shop's multiplier and expression.
         *
         * @param shop
         *            the owning shop, or {@code null}
         * @param player
         *            the player viewing or purchasing the item, or {@code null}
         * @return the effective non-negative multiplier
         */
        public double getEffectiveMultiplier(NPCShop shop, Player player) {
            double base = multiplier != null ? sanitizeMultiplier(multiplier)
                    : (shop != null ? shop.getMultiplier() : 1.0);
            String expr = multiplierExpression != null && !multiplierExpression.isEmpty() ? multiplierExpression
                    : (shop != null ? shop.getMultiplierExpression() : null);
            if (expr == null || expr.isEmpty() || player == null)
                return base;
            return sanitizeMultiplier(base * evaluateMultiplierExpression(expr, player));
        }

        /**
         * Returns this item's trade cost multiplier override, or {@code null} if it inherits from the owning shop.
         *
         * @return the multiplier override, or {@code null}
         */
        public Double getMultiplier() {
            return multiplier;
        }

        /**
         * Returns this item's dynamic multiplier expression override, or {@code null} if it inherits from the owning
         * shop.
         *
         * @return the multiplier expression override, or {@code null}
         */
        public String getMultiplierExpression() {
            return multiplierExpression;
        }

        public List<NPCShopAction> getResult() {
            return result;
        }

        private void onClick(NPCShop shop, NPCShopStorage storage, Player player, InventoryMultiplexer inventory,
                boolean shiftClick, boolean secondClick) {
            if (isClickableExpression != null) {
                try {
                    CompiledExpression expr = CitizensAPI.getExpressionRegistry().compile(isClickableExpression);
                    ExpressionScope scope = ExpressionScope.create(player);
                    if (!expr.evaluateAsBoolean(scope))
                        return;
                } catch (ExpressionCompileException e) {
                    e.printStackTrace();
                }
            }
            // TODO: InventoryMultiplexer could be lifted up to transact in apply(), which would be cleaner.
            // if this is done, it should probably refresh after every transaction application
            if (globalTimesPurchasable > 0 && npurchases >= globalTimesPurchasable)
                return;

            double effectiveMultiplier = getEffectiveMultiplier(shop, player);
            if (timesPurchasable > 0 && purchases.getOrDefault(player.getUniqueId(), 0) >= timesPurchasable) {
                if (alreadyPurchasedMessage != null) {
                    Messaging.sendColorless(player, placeholders(alreadyPurchasedMessage, player, effectiveMultiplier));
                }
                return;
            }
            if (clickToConfirmMessage != null && !secondClick) {
                Messaging.sendColorless(player, placeholders(clickToConfirmMessage, player, effectiveMultiplier));
                return;
            }
            int max = Integer.MAX_VALUE;
            if (maxRepeatsOnShiftClick && shiftClick) {
                for (NPCShopAction action : cost) {
                    int r = action.getMaxRepeats(player, inventory, effectiveMultiplier);
                    if (r != -1) {
                        max = Math.min(max, r);
                    }
                }
                if (max == 0)
                    return;
            }
            int repeats = max == Integer.MAX_VALUE ? 1 : max;
            List<Transaction> take = apply(cost,
                    action -> action.take(storage, player, inventory, repeats, effectiveMultiplier));
            if (take == null) {
                if (costMessage != null) {
                    Messaging.sendColorless(player, placeholders(costMessage, player, effectiveMultiplier));
                }
                return;
            }
            if (apply(result, action -> action.grant(storage, player, inventory, repeats)) == null) {
                take.forEach(Transaction::rollback);
                return;
            }
            if (resultMessage != null) {
                Messaging.sendColorless(player, placeholders(resultMessage, player, effectiveMultiplier));
            }
            if (timesPurchasable > 0) {
                purchases.put(player.getUniqueId(), purchases.getOrDefault(player.getUniqueId(), 0) + 1);
            }
            if (globalTimesPurchasable > 0) {
                npurchases++;
            }
            if (NPCShopPurchaseEvent.HANDLERS.getRegisteredListeners().length > 0) {
                Bukkit.getPluginManager().callEvent(new NPCShopPurchaseEvent(player, shop, this));
            }
        }

        private String placeholders(String string, Player player, double effectiveMultiplier) {
            string = Placeholders.replace(string, player);
            StringBuffer sb = new StringBuffer();
            Matcher matcher = PLACEHOLDER_REGEX.matcher(string);
            while (matcher.find()) {
                if (matcher.group(1).equalsIgnoreCase("times_purchasable")) {
                    matcher.appendReplacement(sb, Integer.toString(timesPurchasable));
                } else if (matcher.group(1).equalsIgnoreCase("multiplier")) {
                    matcher.appendReplacement(sb, formatMultiplier(effectiveMultiplier));
                } else if (matcher.group(1).equalsIgnoreCase("cost")) {
                    if (cost.isEmpty()) {
                        matcher.appendReplacement(sb, "");
                    } else {
                        matcher.appendReplacement(sb,
                                Joiner.on(", ")
                                        .join(Iterables.transform(cost, action -> action.describe(effectiveMultiplier)))
                                        .replace("$", "\\$").replace("{", "\\{"));
                    }
                } else {
                    if (result.isEmpty()) {
                        matcher.appendReplacement(sb, "");
                    } else {
                        matcher.appendReplacement(sb,
                                Joiner.on(", ")
                                        .join(Iterables.transform(result, NPCShopAction::describe))
                                        .replace("$", "\\$").replace("{", "\\{"));
                    }
                }
            }
            matcher.appendTail(sb);
            return sb.toString();
        }

        public void resetPurchaseHistory() {
            purchases.clear();
        }

        public void resetPurchaseHistory(UUID playerUUID) {
            purchases.remove(playerUUID);
        }

        /**
         * Sets this item's trade cost multiplier override, or {@code null} to inherit from the owning shop.
         *
         * @param multiplier
         *            a finite non-negative multiplier, or {@code null} to inherit
         * @throws IllegalArgumentException
         *             if {@code multiplier} is non-null and negative, {@code NaN}, or infinite
         */
        public void setMultiplier(Double multiplier) {
            if (multiplier != null && (!Double.isFinite(multiplier) || multiplier < 0))
                throw new IllegalArgumentException("Multiplier must be a finite non-negative number");
            this.multiplier = multiplier;
        }

        /**
         * Sets this item's dynamic multiplier expression override, or {@code null}/blank to inherit from the owning
         * shop.
         *
         * @param expression
         *            the expression or placeholder string, or {@code null} to inherit
         */
        public void setMultiplierExpression(String expression) {
            this.multiplierExpression = expression == null || expression.trim().isEmpty() ? null : expression.trim();
        }

        public void setDisplayItem(ItemStack itemstack) {
            this.display = itemstack == null ? null : itemstack.clone();
            if (this.display == null)
                return;
            if (defaultName != null) {
                ItemMeta meta = display.getItemMeta();
                meta.setDisplayName(defaultName.replace("<itemname>", meta.getItemName()));
                display.setItemMeta(meta);
            }
            if (!defaultLore.isEmpty()) {
                List<String> output = new ArrayList<>();
                ItemMeta meta = display.getItemMeta();
                for (String lore : defaultLore) {
                    if (lore.trim().equals("<itemlore>")) {
                        output.addAll(meta.getLore());
                    } else {
                        output.add(lore);
                    }
                }
                meta.setLore(output);
                display.setItemMeta(meta);
            }
        }

        private static final Pattern PLACEHOLDER_REGEX = Pattern.compile("<(cost|result|times_purchasable|multiplier)>",
                Pattern.CASE_INSENSITIVE);
    }

    @Menu(title = "NPC Shop Item Editor", type = InventoryType.CHEST, dimensions = { 6, 9 })
    public static class NPCShopItemEditor extends InventoryMenuPage {
        @MenuPattern(
                offset = { 0, 6 },
                slots = { @MenuSlot(pat = 'x', material = Material.AIR) },
                value = "xxx\nxxx\nxxx")
        private InventoryMenuPattern actionItems;
        private NPCShopItem base;
        private final Consumer<NPCShopItem> callback;
        @MenuPattern(
                offset = { 0, 0 },
                slots = { @MenuSlot(pat = 'x', material = Material.AIR) },
                value = "xxx\nxxx\nxxx")
        private InventoryMenuPattern costItems;
        private MenuContext ctx;
        private final NPCShopItem modified;

        public NPCShopItemEditor(NPCShopItem item, Consumer<NPCShopItem> consumer) {
            base = item;
            modified = base.clone();
            callback = consumer;
        }

        private ItemStack editTitle(ItemStack item, Function<String, String> transform) {
            ItemMeta meta = item.getItemMeta();
            meta.setDisplayName(transform.apply(meta.hasDisplayName() ? meta.getDisplayName() : ""));
            item.setItemMeta(meta);
            return item;
        }

        @Override
        public void initialise(MenuContext ctx) {
            this.ctx = ctx;
            if (modified.display != null) {
                ctx.getSlot(9 * 4 + 4).setItemStack(modified.getDisplayItem(null));
            }
            ctx.getSlot(9 * 4 + 7).setItemStack(new ItemStack(Material.APPLE), "Reset purchase history",
                    modified.purchases.size() + " purchases");
            ctx.getSlot(9 * 4 + 7).setClickHandler(e -> {
                modified.resetPurchaseHistory();
                ctx.getSlot(9 * 4 + 7).setDescription(modified.purchases.size() + " purchases");
            });

            ctx.getSlot(9 * 3 + 6).setItemStack(new ItemStack(Material.EGG), "Number of purchases limit per player",
                    "Times purchasable: " + modified.timesPurchasable
                            + (modified.timesPurchasable == 0 ? " (no limit)" : ""));
            ctx.getSlot(9 * 3 + 6).setClickHandler(e -> ctx.getMenu()
                    .transition(InputMenus.stringSetter(() -> String.valueOf(modified.timesPurchasable), s -> {
                        modified.timesPurchasable = Integer.parseInt(s);
                        ctx.getSlot(9 * 4 + 2).setDescription("Times purchasable: " + modified.timesPurchasable
                                + (modified.timesPurchasable == 0 ? " (no limit)" : ""));
                    })));
            ctx.getSlot(9 * 4 + 6).setItemStack(new ItemStack(Material.EGG), "Global number of purchases limit",
                    "Times purchasable: " + modified.globalTimesPurchasable
                            + (modified.globalTimesPurchasable == 0 ? " (no limit)" : ""));
            ctx.getSlot(9 * 4 + 6).setClickHandler(e -> ctx.getMenu()
                    .transition(InputMenus.stringSetter(() -> String.valueOf(modified.globalTimesPurchasable), s -> {
                        modified.globalTimesPurchasable = Integer.parseInt(s);
                        ctx.getSlot(9 * 4 + 2).setDescription("Times purchasable: " + modified.globalTimesPurchasable
                                + (modified.globalTimesPurchasable == 0 ? " (no limit)" : ""));
                    })));

            ctx.getSlot(9 * 4 + 2).setItemStack(new ItemStack(Util.getFallbackMaterial("OAK_SIGN", "SIGN")),
                    "Set already purchased message, currently:\n",
                    modified.alreadyPurchasedMessage == null ? "Unset" : modified.alreadyPurchasedMessage);
            ctx.getSlot(9 * 4 + 2).setClickHandler(e -> InputMenus.runChatStringSetter(ctx.getMenu(), e,
                    "Enter the new already purchased message, currently:<br>[[" + modified.alreadyPurchasedMessage,
                    s -> {
                        modified.alreadyPurchasedMessage = s;
                        ctx.getSlot(9 * 4 + 2).setDescription(modified.alreadyPurchasedMessage);
                    }));

            ctx.getSlot(9 * 3 + 3).setItemStack(
                    new ItemStack(Util.getFallbackMaterial("GREEN_WOOL", "EMERALD", "OAK_SIGN", "SIGN")),
                    "Set successful click message, currently:\n",
                    modified.resultMessage == null ? "Unset" : modified.resultMessage);
            ctx.getSlot(9 * 3 + 3).setClickHandler(e -> InputMenus.runChatStringSetter(ctx.getMenu(), e,
                    "Enter the new successful click message, currently:<br>[[" + modified.resultMessage, s -> {
                        modified.resultMessage = s;
                        ctx.getSlot(9 * 3 + 3).setDescription(modified.resultMessage);
                    }));

            ctx.getSlot(9 * 3 + 2).setItemStack(new ItemStack(Util.getFallbackMaterial("RED_WOOL", "OAK_SIGN", "SIGN")),
                    "Set unsuccessful click message, currently:\n",
                    modified.costMessage == null ? "Unset" : modified.costMessage);
            ctx.getSlot(9 * 3 + 2).setClickHandler(e -> InputMenus.runChatStringSetter(ctx.getMenu(), e,
                    "Enter the new unsuccessful click message, currently:<br>[[" + modified.costMessage, s -> {
                        modified.costMessage = s;
                        ctx.getSlot(9 * 3 + 6).setDescription(modified.costMessage);
                    }));

            ctx.getSlot(9 * 3 + 5).setItemStack(new ItemStack(Util.getFallbackMaterial("FEATHER", "OAK_SIGN", "SIGN")),
                    "Set click to confirm message.",
                    "For example, 'click again to buy this item'\nYou can use <cost> or <result> placeholders.\nCurrently:\n"
                            + (modified.clickToConfirmMessage == null ? "Unset" : modified.clickToConfirmMessage));
            ctx.getSlot(9 * 3 + 5).setClickHandler(e -> InputMenus.runChatStringSetter(ctx.getMenu(), e,
                    "Enter the new click to confirm message, currently:<br>[[" + modified.clickToConfirmMessage, s -> {
                        modified.clickToConfirmMessage = s;
                        ctx.getSlot(9 * 3 + 5).setDescription(modified.clickToConfirmMessage);
                    }));

            ctx.getSlot(9 * 3 + 4).setItemStack(new ItemStack(Material.REDSTONE),
                    "Sell as many times as possible on shift click\n", "Currently: " + modified.maxRepeatsOnShiftClick);
            ctx.getSlot(9 * 3 + 4).setClickHandler(
                    InputMenus.toggler(res -> modified.maxRepeatsOnShiftClick = res, modified.maxRepeatsOnShiftClick));

            ctx.getSlot(9 * 3 + 2).setItemStack(new ItemStack(Material.BEACON), "Set visibility expression\n",
                    "Currently: " + modified.isVisibleExpression);
            ctx.getSlot(9 * 3 + 2).setClickHandler(e -> InputMenus.runChatStringSetter(ctx.getMenu(), e,
                    "Enter the visibility expression, currently:<br>[[" + modified.isVisibleExpression, s -> {
                        modified.isVisibleExpression = s;
                        ctx.getSlot(9 * 3 + 2).setDescription(modified.isVisibleExpression);
                    }));

            ctx.getSlot(9 * 4 + 2).setItemStack(new ItemStack(Material.ANVIL), "Set clickable expression\n",
                    "Currently: " + modified.isClickableExpression);
            ctx.getSlot(9 * 4 + 2).setClickHandler(e -> InputMenus.runChatStringSetter(ctx.getMenu(), e,
                    "Enter the clickable expression, currently:<br>[[" + modified.isClickableExpression, s -> {
                        modified.isClickableExpression = s;
                        ctx.getSlot(9 * 4 + 2).setDescription(modified.isClickableExpression);
                    }));

            ctx.getSlot(9 * 3 + 7).setItemStack(new ItemStack(Material.GOLD_NUGGET), "Set trade multiplier override",
                    formatItemMultiplierDescription(modified.multiplier));
            ctx.getSlot(9 * 3 + 7).setClickHandler(e -> {
                if (!e.getWhoClicked().hasPermission("citizens.admin")
                        && !e.getWhoClicked().hasPermission("citizens.npc.shop.editor.set-multiplier")) {
                    e.setCancelled(true);
                    Messaging.sendTr(e.getWhoClicked(), CommandMessages.NO_PERMISSION);
                    return;
                }
                if (e.isRightClick()) {
                    e.setCancelled(true);
                    modified.setMultiplier(null);
                    ctx.getSlot(9 * 3 + 7).setDescription(formatItemMultiplierDescription(null));
                    return;
                }
                ctx.getMenu().transition(InputMenus.filteredStringSetter("Trade multiplier (blank to inherit)",
                        () -> modified.multiplier == null ? "" : formatMultiplier(modified.multiplier), s -> {
                            String trimmed = s == null ? "" : Messaging.stripColor(s).trim();
                            if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("reset")
                                    || trimmed.equalsIgnoreCase("inherit")) {
                                modified.setMultiplier(null);
                                return true;
                            }
                            Double value = Doubles.tryParse(trimmed);
                            if (value == null || !Double.isFinite(value) || value < 0)
                                return false;
                            modified.setMultiplier(value);
                            return true;
                        }));
            });

            ctx.getSlot(9 * 3 + 8).setItemStack(
                    new ItemStack(Util.getFallbackMaterial("COMPARATOR", "REDSTONE_COMPARATOR")),
                    "Set multiplier expression override",
                    formatItemExpressionDescription(modified.multiplierExpression));
            ctx.getSlot(9 * 3 + 8).setClickHandler(e -> {
                if (!e.getWhoClicked().hasPermission("citizens.admin")
                        && !e.getWhoClicked().hasPermission("citizens.npc.shop.editor.set-multiplier")) {
                    e.setCancelled(true);
                    Messaging.sendTr(e.getWhoClicked(), CommandMessages.NO_PERMISSION);
                    return;
                }
                if (e.isRightClick()) {
                    e.setCancelled(true);
                    modified.setMultiplierExpression(null);
                    ctx.getSlot(9 * 3 + 8).setDescription(formatItemExpressionDescription(null));
                    return;
                }
                InputMenus.runChatStringSetter(ctx.getMenu(), e,
                        "Enter the multiplier expression or placeholder, currently:<br>[["
                                + (modified.multiplierExpression == null ? "Inherit from shop"
                                        : modified.multiplierExpression),
                        s -> {
                            modified.setMultiplierExpression(s);
                            ctx.getSlot(9 * 3 + 8)
                                    .setDescription(formatItemExpressionDescription(modified.multiplierExpression));
                        });
            });

            int pos = 0;

            for (GUI template : NPCShopAction.getGUIs()) {
                if (template.createMenuItem(null) == null)
                    continue;

                NPCShopAction oldCost = modified.cost.stream().filter(template::manages).findFirst().orElse(null);
                costItems.getSlots().get(pos)
                        .setItemStack(editTitle(template.createMenuItem(oldCost), title -> title + " Cost"));
                costItems.getSlots().get(pos).setClickHandler(event -> {
                    if (!event.getWhoClicked().hasPermission("citizens.admin")
                            && !template.canUse(event.getWhoClicked())) {
                        event.setCancelled(true);
                        Messaging.sendTr(event.getWhoClicked(), CommandMessages.NO_PERMISSION);
                        return;
                    }
                    ctx.getMenu().transition(
                            template.createEditor(oldCost, cost -> modified.changeCost(template::manages, cost)));
                });

                NPCShopAction oldResult = modified.result.stream().filter(template::manages).findFirst().orElse(null);
                actionItems.getSlots().get(pos)
                        .setItemStack(editTitle(template.createMenuItem(oldResult), title -> title + " Result"));
                actionItems.getSlots().get(pos).setClickHandler(event -> {
                    if (!event.getWhoClicked().hasPermission("citizens.admin")
                            && !template.canUse(event.getWhoClicked())) {
                        event.setCancelled(true);
                        Messaging.sendTr(event.getWhoClicked(), CommandMessages.NO_PERMISSION);
                        return;
                    }
                    ctx.getMenu().transition(template.createEditor(oldResult,
                            result -> modified.changeResult(template::manages, result)));
                });

                pos++;
            }
        }

        private String formatItemExpressionDescription(String expr) {
            return "Currently: " + (expr == null ? "Inherit from shop" : expr)
                    + "\nLeft click to set, right click to inherit";
        }

        private String formatItemMultiplierDescription(Double mult) {
            return "Currently: " + (mult == null ? "Inherit from shop" : formatMultiplier(mult) + "x")
                    + "\nLeft click to set, right click to inherit";
        }

        @MenuSlot(slot = { 5, 3 }, material = Material.REDSTONE_BLOCK, amount = 1, title = "<7>Cancel")
        public void onCancel(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            ctx.getMenu().transitionBack();
        }

        @Override
        public void onClose(HumanEntity who) {
            if (base != null && base.display == null) {
                base = null;
            }
            callback.accept(base);
        }

        @MenuSlot(slot = { 4, 5 }, material = Material.BOOK, amount = 1, title = "<f>Set description")
        public void onEditDescription(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            event.setCancelled(true);
            if (modified.display == null)
                return;

            InputMenus.runChatStringSetter(ctx.getMenu(), event,
                    "Type the new item description, currently:<br>[[" + (modified.display.getItemMeta().hasLore()
                            ? Joiner.on("<br>").skipNulls().join(modified.display.getItemMeta().getLore())
                            : "Unset"),
                    description -> {
                        ItemMeta meta = modified.display.getItemMeta();
                        if (description.isEmpty()) {
                            meta.setLore(new ArrayList<>());
                        } else {
                            meta.setLore(Messaging.parseComponentsList(description));
                        }
                        modified.display.setItemMeta(meta);
                    });
        }

        @MenuSlot(slot = { 4, 3 }, material = Material.NAME_TAG, amount = 1, title = "<f>Set name")
        public void onEditName(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            event.setCancelled(true);
            if (modified.display == null)
                return;

            ctx.getMenu().transition(InputMenus.stringSetter(modified.display.getItemMeta()::getDisplayName, name -> {
                ItemMeta meta = modified.display.getItemMeta();
                meta.setDisplayName(ChatColor.RESET + Messaging.parseComponents(name));
                modified.display.setItemMeta(meta);
            }));
        }

        @ClickHandler(slot = { 4, 4 })
        public void onModifyDisplayItem(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            event.setCancelled(true);
            if (event.getCursor() != null) {
                event.setCurrentItem(event.getCursor());
                modified.setDisplayItem(event.getCursor());
            } else {
                event.setCurrentItem(null);
                modified.setDisplayItem(null);
            }
        }

        @MenuSlot(slot = { 5, 4 }, material = Material.TNT, amount = 1, title = "<c>Remove")
        public void onRemove(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            base = null;
            ctx.getMenu().transitionBack();
        }

        @MenuSlot(slot = { 5, 5 }, material = Material.EMERALD_BLOCK, amount = 1, title = "<a>Save")
        public void onSave(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            base = modified;
            ctx.getMenu().transitionBack();
        }
    }

    public static class NPCShopPage {
        @Persist("$key")
        private int index;
        @Persist(keyType = Integer.class, reify = true)
        private final Map<Integer, NPCShopItem> items = new HashMap<>();
        @Persist
        private String title;

        private NPCShopPage() {
        }

        public NPCShopPage(int page) {
            index = page;
        }

        public NPCShopItem getItem(int idx) {
            return items.get(idx);
        }

        public Collection<NPCShopItem> getItems() {
            return items.values();
        }

        public ItemStack getNextPageItem(Player player, int idx) {
            return items.containsKey(idx) ? items.get(idx).getDisplayItem(player) : new ItemStack(Material.FEATHER, 1);
        }

        public ItemStack getPreviousPageItem(Player player, int idx) {
            return items.containsKey(idx) ? items.get(idx).getDisplayItem(player) : new ItemStack(Material.FEATHER, 1);
        }

        public void removeItem(int idx) {
            items.remove(idx);
        }

        public void setItem(int idx, NPCShopItem modified) {
            items.put(idx, modified);
        }
    }

    @Menu(title = "NPC Shop Page Editor", type = InventoryType.CHEST, dimensions = { 5, 9 })
    public static class NPCShopPageSettings extends InventoryMenuPage {
        private MenuContext ctx;
        private final NPCShopPage page;

        public NPCShopPageSettings(NPCShopPage page) {
            this.page = page;
        }

        @MenuSlot(slot = { 0, 4 }, material = Material.FEATHER, amount = 1)
        public void editPageTitle(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            ctx.getMenu().transition(InputMenus.stringSetter(() -> page.title,
                    newTitle -> page.title = newTitle.isEmpty() ? null : newTitle));
        }

        @Override
        public void initialise(MenuContext ctx) {
            this.ctx = ctx;
            ctx.getSlot(4).setDescription("Set page title<br>Currently: " + page.title);
        }

        @MenuSlot(slot = { 4, 4 }, material = Material.TNT, amount = 1, title = "<c>Remove page")
        public void removePage(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            ctx.data().put("removePage", page.index);
            ctx.getMenu().transitionBack();
        }
    }

    public static class NPCShopPurchaseEvent extends Event {
        private final NPCShopItem item;
        private final Player player;
        private final NPCShop shop;

        public NPCShopPurchaseEvent(Player player, NPCShop shop, NPCShopItem item) {
            this.player = player;
            this.shop = shop;
            this.item = item;
        }

        @Override
        public HandlerList getHandlers() {
            return HANDLERS;
        }

        public NPCShopItem getItem() {
            return item;
        }

        public Player getPlayer() {
            return player;
        }

        public NPCShop getShop() {
            return shop;
        }

        public static HandlerList getHandlerList() {
            return HANDLERS;
        }

        private static final HandlerList HANDLERS = new HandlerList();
    }

    @Menu(title = "NPC Shop Editor", type = InventoryType.CHEST, dimensions = { 2, 9 })
    public static class NPCShopSettings extends InventoryMenuPage {
        private MenuContext ctx;
        private final NPCShop shop;
        private final NPCShopStorage storage;
        private final ShopTrait trait;

        public NPCShopSettings(ShopTrait trait, NPCShop shop) {
            this.trait = trait;
            this.shop = shop;
            this.storage = trait != null && trait.storage != null ? trait.storage : shop.storage;
        }

        @Override
        public void initialise(MenuContext ctx) {
            this.ctx = ctx;
            ctx.getSlot(0)
                    .setDescription("<f>Edit permission required to view shop<br>" + shop.getRequiredPermission());
            ctx.getSlot(4).setDescription("<f>Edit shop title<br>" + shop.getTitle());
            if (trait != null) {
                ctx.getSlot(6).setDescription(
                        "<f>Show shop on right click<br>" + shop.getName().equals(trait.rightClickShop));
                ctx.getSlot(8).setDescription("<f>Set shop type<br>" + shop.getShopType());
            }
            boolean economySupported = false;
            try {
                if (Bukkit.getServicesManager().getRegistration(Economy.class).getProvider() != null) {
                    economySupported = true;
                }
            } catch (Throwable t) {
            }
            if (economySupported) {
                ctx.getSlot(1 * 9 + 3).setItemStack(new ItemStack(Material.EMERALD, 1));
                ctx.getSlot(1 * 9 + 3).setDescription(
                        "<f>Shop balance: " + storage.getBalance() + "<br>Click to deposit<br>Shift click to withdraw");
            }
            ctx.getSlot(1 * 9 + 5).setDescription("<f>Set trade multiplier<br>Currently: "
                    + formatMultiplier(shop.getMultiplier()) + "x<br>Left click to edit<br>Right click to reset");
            ctx.getSlot(1 * 9 + 7)
                    .setDescription("<f>Set multiplier expression<br>Currently: "
                            + (shop.getMultiplierExpression() == null ? "Unset" : shop.getMultiplierExpression())
                            + "<br>Left click to edit<br>Right click to clear");
        }

        @MenuSlot(slot = { 1, 3 })
        public void onEditBalance(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            try {
                if (Bukkit.getServicesManager().getRegistration(Economy.class).getProvider() == null)
                    return;
            } catch (Throwable t) {
                return;
            }
            new Object() {
                {
                    Economy economy = Bukkit.getServicesManager().getRegistration(Economy.class).getProvider();
                    double balance = economy.getBalance((Player) event.getWhoClicked());
                    if (event.isShiftClick()) {
                        ctx.getMenu().transition(InputMenus.filteredStringSetter(
                                "Withdraw amount (max: " + storage.getBalance() + ")", () -> "", s -> {
                                    Double amount = Doubles.tryParse(s);
                                    if (amount == null)
                                        return false;
                                    if (amount < 0 || amount > storage.getBalance())
                                        return false;
                                    EconomyResponse response = economy.depositPlayer((Player) event.getWhoClicked(),
                                            amount);
                                    if (!response.transactionSuccess())
                                        return false;
                                    storage.setBalance(storage.getBalance() - amount);
                                    return true;
                                }));
                    } else {
                        ctx.getMenu().transition(InputMenus
                                .filteredStringSetter("Deposit amount (max: " + balance + ")", () -> "", s -> {
                                    Double amount = Doubles.tryParse(s);
                                    if (amount == null)
                                        return false;
                                    if (amount < 0)
                                        return false;
                                    EconomyResponse response = economy.withdrawPlayer((Player) event.getWhoClicked(),
                                            amount);
                                    if (!response.transactionSuccess())
                                        return false;
                                    storage.setBalance(storage.getBalance() + amount);
                                    return true;
                                }));
                    }
                }
            };
        }

        @MenuSlot(slot = { 0, 2 }, material = Material.FEATHER, amount = 1, title = "<f>Edit shop items")
        public void onEditItems(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            ctx.getMenu().transition(new NPCShopContentsEditor(shop));
        }

        @MenuSlot(slot = { 0, 0 }, compatMaterial = { "OAK_SIGN", "SIGN" }, amount = 1)
        public void onPermissionChange(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            ctx.getMenu().transition(InputMenus.stringSetter(shop::getRequiredPermission, shop::setPermission));
        }

        @MenuSlot(slot = { 0, 8 }, material = Material.CHEST, amount = 1, title = "<f>Set shop type")
        public void onSetInventoryType(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            if (!event.getWhoClicked().hasPermission("citizens.admin")
                    && !event.getWhoClicked().hasPermission("citizens.npc.shop.editor.set-shop-type")) {
                event.setCancelled(true);
                Messaging.sendTr(event.getWhoClicked(), CommandMessages.NO_PERMISSION);
                return;
            }
            ctx.getMenu().transition(InputMenus.picker("Set shop type",
                    (Choice<ShopType> choice) -> shop.setShopType(choice.getValue()),
                    Choice.of(ShopType.DEFAULT, Material.CHEST, "Default (5x9 chest)",
                            shop.getShopType() == ShopType.DEFAULT),
                    Choice.of(ShopType.CHEST_4X9, Material.CHEST, "4x9 chest",
                            shop.getShopType() == ShopType.CHEST_4X9),
                    Choice.of(ShopType.CHEST_3X9, Material.CHEST, "3x9 chest",
                            shop.getShopType() == ShopType.CHEST_3X9),
                    Choice.of(ShopType.CHEST_2X9, Material.CHEST, "2x9 chest",
                            shop.getShopType() == ShopType.CHEST_2X9),
                    Choice.of(ShopType.CHEST_1X9, Material.CHEST, "1x9 chest",
                            shop.getShopType() == ShopType.CHEST_1X9),
                    Choice.of(ShopType.TRADER, Material.EMERALD, "Trader", shop.getShopType() == ShopType.TRADER)));
        }

        @MenuSlot(slot = { 1, 5 }, material = Material.GOLD_NUGGET, amount = 1)
        public void onSetMultiplier(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            if (!event.getWhoClicked().hasPermission("citizens.admin")
                    && !event.getWhoClicked().hasPermission("citizens.npc.shop.editor.set-multiplier")) {
                event.setCancelled(true);
                Messaging.sendTr(event.getWhoClicked(), CommandMessages.NO_PERMISSION);
                return;
            }
            if (event.isRightClick()) {
                event.setCancelled(true);
                shop.setMultiplier(1.0);
                ctx.getSlot(1 * 9 + 5).setDescription("<f>Set trade multiplier<br>Currently: "
                        + formatMultiplier(shop.getMultiplier()) + "x<br>Left click to edit<br>Right click to reset");
                return;
            }
            ctx.getMenu().transition(InputMenus.filteredStringSetter("Trade multiplier",
                    () -> formatMultiplier(shop.getMultiplier()), s -> {
                        if (s == null)
                            return false;
                        Double value = Doubles.tryParse(Messaging.stripColor(s).trim());
                        if (value == null || !Double.isFinite(value) || value < 0)
                            return false;
                        shop.setMultiplier(value);
                        return true;
                    }));
        }

        @MenuSlot(slot = { 1, 7 }, compatMaterial = { "COMPARATOR", "REDSTONE_COMPARATOR" }, amount = 1)
        public void onSetMultiplierExpression(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            if (!event.getWhoClicked().hasPermission("citizens.admin")
                    && !event.getWhoClicked().hasPermission("citizens.npc.shop.editor.set-multiplier")) {
                event.setCancelled(true);
                Messaging.sendTr(event.getWhoClicked(), CommandMessages.NO_PERMISSION);
                return;
            }
            if (event.isRightClick()) {
                event.setCancelled(true);
                shop.setMultiplierExpression(null);
                ctx.getSlot(1 * 9 + 7).setDescription(
                        "<f>Set multiplier expression<br>Currently: Unset<br>Left click to edit<br>Right click to clear");
                return;
            }
            InputMenus.runChatStringSetter(ctx.getMenu(), event,
                    "Enter the multiplier expression or placeholder, currently:<br>[["
                            + (shop.getMultiplierExpression() == null ? "Unset" : shop.getMultiplierExpression()),
                    s -> {
                        shop.setMultiplierExpression(s);
                        ctx.getSlot(1 * 9 + 7).setDescription("<f>Set multiplier expression<br>Currently: "
                                + (shop.getMultiplierExpression() == null ? "Unset" : shop.getMultiplierExpression())
                                + "<br>Left click to edit<br>Right click to clear");
                    });
        }

        @MenuSlot(slot = { 0, 4 }, material = Material.NAME_TAG, amount = 1)
        public void onSetTitle(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            ctx.getMenu().transition(InputMenus.stringSetter(shop::getTitle, shop::setTitle));
        }

        @MenuSlot(slot = { 0, 6 }, compatMaterial = { "COMMAND_BLOCK", "COMMAND" }, amount = 1)
        public void onToggleRightClick(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            if (!event.getWhoClicked().hasPermission("citizens.admin")
                    && !event.getWhoClicked().hasPermission("citizens.npc.shop.editor.show-on-right-click")) {
                event.setCancelled(true);
                Messaging.sendTr(event.getWhoClicked(), CommandMessages.NO_PERMISSION);
                return;
            }
            event.setCancelled(true);
            if (trait == null)
                return;

            if (shop.getName().equals(trait.rightClickShop)) {
                trait.rightClickShop = null;
            } else {
                trait.rightClickShop = shop.name;
            }
            ctx.getSlot(6)
                    .setDescription("<f>Show shop on right click<br>" + shop.getName().equals(trait.rightClickShop));
        }

        @MenuSlot(slot = { 1, 1 }, material = Material.ENDER_CHEST, amount = 1, title = "<f>View inventory")
        public void onViewItemStorage(InventoryMenuSlot slot, CitizensInventoryClickEvent event) {
            ctx.getMenu().transition(storage.createInventoryViewer(event.getWhoClicked()));
        }
    }

    public static class NPCShopStorage {
        @Persist
        private double balance;
        @Persist
        private List<ItemStack> inventory = new ArrayList<>();
        @Persist
        private int inventorySizeLimit = -1;
        @Persist
        private boolean unlimited = true;

        public boolean canAdd(int n) {
            return inventorySizeLimit == -1 || inventory.size() + n < inventorySizeLimit;
        }

        public InventoryMenuPage createInventoryViewer(HumanEntity whoClicked) {
            return new InventoryViewer(this);
        }

        public double getBalance() {
            return balance;
        }

        public ItemStack[] getInventory() {
            return inventory.toArray(new ItemStack[0]);
        }

        public int getInventorySizeLimit() {
            return inventorySizeLimit;
        }

        public boolean isUnlimited() {
            return unlimited;
        }

        public void setBalance(double amount) {
            if (isUnlimited())
                return;
            this.balance = amount;
        }

        public void setInventory(List<ItemStack> items) {
            this.inventory = items;
        }

        public void setInventorySizeLimit(int limit) {
            this.inventorySizeLimit = limit;
        }

        public void setUnlimited(boolean res) {
            this.unlimited = res;
        }

        public void transact(Consumer<ItemStack[]> action) {
            transact(action, 0);
        }

        public void transact(Consumer<ItemStack[]> action, int additional) {
            if (isUnlimited())
                return;
            ItemStack[] items = inventory.toArray(new ItemStack[0]);
            action.accept(items);
            inventory = Arrays.stream(items).filter(i -> i != null && i.getAmount() > 0 && i.getType() != Material.AIR)
                    .collect(Collectors.toList());
        }

        @Menu(title = "Item storage", dimensions = { 4, 9 })
        public static class InventoryViewer extends InventoryMenuPage {
            private MenuContext ctx;
            private NPCShopStorage storage;

            public InventoryViewer() {
            }

            public InventoryViewer(NPCShopStorage storage) {
                this.storage = storage;
            }

            @Override
            public void initialise(MenuContext ctx) {
                this.ctx = ctx;
                for (int i = 0; i < 3 * 9; i++) {
                    InventoryMenuSlot slot = ctx.getSlot(i);
                    slot.clear();
                    slot.setClickHandler(evt -> evt.setCancelled(false));
                    if (i >= storage.inventory.size())
                        break;
                    slot.setItemStack(storage.inventory.get(i).clone());
                }
                ctx.getSlot(3 * 9 + 1).setItemStack(new ItemStack(Material.BEACON), "Unlimited<br>",
                        storage.isUnlimited() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off");
                ctx.getSlot(3 * 9 + 1)
                        .addClickHandler(InputMenus.toggler(res -> storage.setUnlimited(res), storage.isUnlimited()));
                ctx.getSlot(3 * 9 + 2).setItemStack(
                        new ItemStack(Util.getFallbackMaterial("COMPARATOR", "REDSTONE_COMPARATOR")),
                        "Inventory size limit", storage.getInventorySizeLimit() == -1 ? ChatColor.GREEN + "Unlimited"
                                : ChatColor.YELLOW + "" + storage.getInventorySizeLimit());
                ctx.getSlot(3 * 9 + 2).addClickHandler(evt -> ctx.getMenu().transition(
                        InputMenus.filteredStringSetter(() -> Integer.toString(storage.getInventorySizeLimit()), s -> {
                            if (Ints.tryParse(s) == null)
                                return false;
                            storage.setInventorySizeLimit(Ints.tryParse(s));
                            return true;
                        })));
            }

            @Override
            public void onClose(HumanEntity player) {
                List<ItemStack> items = new ArrayList<>();
                for (int i = 0; i < 3 * 9; i++) {
                    if (ctx.getSlot(i).getCurrentItem() != null) {
                        items.add(ctx.getSlot(i).getCurrentItem().clone());
                    }
                }
                storage.setInventory(items);
            }
        }
    }

    @Menu(title = "Shop", type = InventoryType.CHEST, dimensions = { 5, 9 })
    public static class NPCShopViewer extends InventoryMenuPage {
        private MenuContext ctx;
        private int currentPage = 0;
        private NPCShopItem lastClickedItem;
        private final Player player;
        private final NPCShop shop;
        private final NPCShopStorage storage;

        public NPCShopViewer(NPCShop shop, NPCShopStorage storage, Player player) {
            this.shop = shop;
            this.player = player;
            this.storage = storage;
        }

        public void changePage(int newPage) {
            currentPage = newPage;
            NPCShopPage page = shop.pages.get(currentPage);
            if (page.title != null && !page.title.isEmpty()) {
                CitizensAPI.getScheduler().runEntityTaskLater(player,
                        () -> ctx.setTitle(Placeholders.replace(page.title, player)), 1);
            }
            for (int i = 0; i < ctx.getInventory().getSize(); i++) {
                ctx.getSlot(i).clear();
                NPCShopItem item = page.getItem(i);
                if (item == null)
                    continue;

                ctx.getSlot(i).setItemStack(item.getDisplayItem(shop, player));
                ctx.getSlot(i).setClickHandler(evt -> {
                    evt.setCancelled(true);
                    item.onClick(shop, storage, (Player) evt.getWhoClicked(),
                            new InventoryMultiplexer(evt.getWhoClicked().getInventory()), evt.isShiftClick(),
                            lastClickedItem == item);
                    lastClickedItem = item;
                });
            }
            InventoryMenuSlot prev = ctx.getSlot(shop.getShopType().prevSlotIndex);
            InventoryMenuSlot next = ctx.getSlot(shop.getShopType().nextSlotIndex);
            if (currentPage > 0) {
                prev.clear();
                prev.setItemStack(page.getPreviousPageItem(player, shop.getShopType().prevSlotIndex),
                        "Previous page (" + newPage + ")");
                prev.setClickHandler(evt -> {
                    evt.setCancelled(true);
                    changePage(currentPage - 1);
                });
            }
            if (currentPage + 1 < shop.pages.size()) {
                next.clear();
                next.setItemStack(page.getNextPageItem(player, shop.getShopType().nextSlotIndex),
                        "Next page (" + (newPage + 1) + ")");
                next.setClickHandler(evt -> {
                    evt.setCancelled(true);
                    changePage(currentPage + 1);
                });
            }
        }

        @Override
        public Inventory createInventory(String title) {
            return Bukkit.createInventory(null, shop.getShopType().inventorySize, shop.getTitle().isEmpty() ? "Shop"
                    : Messaging.parseComponents(Placeholders.replace(shop.getTitle(), player)));
        }

        @Override
        public void initialise(MenuContext ctx) {
            this.ctx = ctx;
            changePage(currentPage);
        }
    }

    public static class NPCTraderShopViewer implements Listener {
        private int lastClickedTrade = -1;
        private final Player player;
        private int selectedTrade = -1;
        private final NPCShop shop;
        private final NPCShopStorage storage;
        private final Map<Integer, NPCShopItem> trades;
        private final Object view;

        public NPCTraderShopViewer(NPCShop shop, NPCShopStorage storage, Player player) {
            this.shop = shop;
            this.player = player;
            this.storage = storage;
            Map<Integer, NPCShopItem> tradesMap = new HashMap<>();
            Merchant merchant = Bukkit.createMerchant(shop.getTitle());
            List<MerchantRecipe> recipes = new ArrayList<>();
            for (NPCShopPage page : shop.pages) {
                for (NPCShopItem item : page.items.values()) {
                    ItemStack result = item.getDisplayItem(shop, player);
                    if (result == null)
                        continue;
                    double effectiveMultiplier = item.getEffectiveMultiplier(shop, player);
                    MerchantRecipe recipe = new MerchantRecipe(result.clone(), 100000000);
                    for (NPCShopAction action : item.cost) {
                        if (!(action instanceof ItemAction))
                            continue;
                        ItemAction ia = (ItemAction) action;
                        for (ItemStack stack : ia.items) {
                            if (recipe.getIngredients().size() >= 2)
                                break;
                            int remaining = ItemAction.scaleAmount(stack.getAmount(), effectiveMultiplier);
                            if (remaining <= 0)
                                continue;
                            stack = stack.clone();
                            if (ia.metaFilter.size() > 0) {
                                ItemMeta im = stack.getItemMeta();
                                for (NamespacedKey nk : Lists.newArrayList(im.getPersistentDataContainer().getKeys())) {
                                    im.getPersistentDataContainer().remove(nk);
                                }
                                NMS.clearCustomNBT(im);
                                stack.setItemMeta(im);
                            }
                            int maxStack = Math.max(1, stack.getMaxStackSize());
                            while (remaining > 0 && recipe.getIngredients().size() < 2) {
                                int chunk = Math.min(remaining, maxStack);
                                ItemStack ingredient = stack.clone();
                                ingredient.setAmount(chunk);
                                recipe.addIngredient(ingredient);
                                remaining -= chunk;
                            }
                        }
                        if (recipe.getIngredients().size() >= 2)
                            break;
                    }
                    if (recipe.getIngredients().size() == 0)
                        continue;
                    tradesMap.put(recipes.size(), item);
                    recipes.add(recipe);
                }
            }
            merchant.setRecipes(recipes);
            trades = tradesMap;
            view = player.openMerchant(merchant, true);
        }

        private int detectSelectedTrade(ItemStack item) {
            List<Integer> dupes = new ArrayList<>();
            for (Map.Entry<Integer, NPCShopItem> entry : trades.entrySet()) {
                ItemStack result = entry.getValue().getDisplayItem(shop, player);
                if (result == null || !item.isSimilar(result))
                    continue;
                dupes.add(entry.getKey());
            }
            if (dupes.size() == 1)
                return dupes.get(0);
            return -1;
        }

        @EventHandler
        public void onInventoryClick(InventoryClickEvent evt) {
            try {
                if (!GET_VIEW.invoke(evt).equals(view) || evt.getSlotType() != SlotType.RESULT)
                    return;
            } catch (Throwable e) {
                e.printStackTrace();
                return;
            }
            evt.setCancelled(true);
            if (evt.getCurrentItem() != null && evt.getCurrentItem().getType() != Material.AIR) {
                int detected = detectSelectedTrade(evt.getCurrentItem());
                if (detected != -1 && detected != selectedTrade) {
                    selectedTrade = detected;
                    lastClickedTrade = -1;
                }
            }
            if (selectedTrade == -1)
                return;
            if (!trades.containsKey(selectedTrade)) {
                Messaging.severe("Invalid trade selection", selectedTrade, "from", evt.getWhoClicked());
                return;
            }
            if (!evt.getAction().name().contains("PICKUP")
                    || (evt.getCursor() != null && evt.getCursor().getType() != Material.AIR))
                return;
            Inventory syntheticInventory = Bukkit.createInventory(null, 9);
            syntheticInventory.setItem(0, evt.getClickedInventory().getItem(0));
            syntheticInventory.setItem(1, evt.getClickedInventory().getItem(1));

            InventoryMultiplexer multiplexer = new InventoryMultiplexer(player.getInventory(), syntheticInventory);
            trades.get(selectedTrade).onClick(shop, storage, player, multiplexer, evt.getClick().isShiftClick(),
                    lastClickedTrade == selectedTrade);
            evt.getClickedInventory().setItem(0, syntheticInventory.getItem(0));
            evt.getClickedInventory().setItem(1, syntheticInventory.getItem(1));
            lastClickedTrade = selectedTrade;
        }

        @EventHandler
        public void onInventoryClose(InventoryCloseEvent evt) {
            if (!evt.getPlayer().equals(player))
                return;
            HandlerList.unregisterAll(this);
        }

        @EventHandler
        public void onTradeSelect(TradeSelectEvent evt) {
            try {
                if (!GET_VIEW.invoke(evt).equals(view))
                    return;
            } catch (Throwable e) {
                e.printStackTrace();
                return;
            }
            selectedTrade = evt.getIndex();
            lastClickedTrade = -1;
        }

        private static final MethodHandle GET_VIEW = NMS.getMethodHandle(InventoryEvent.class, "getView", true);
    }

    public enum ShopType {
        CHEST_1X9(1 * 9, 7, 6, 8),
        CHEST_2X9(2 * 9),
        CHEST_3X9(3 * 9),
        CHEST_4X9(4 * 9),
        DEFAULT(5 * 9),
        TRADER(5 * 9);

        private final int editSlotIndex;
        private final int inventorySize;
        private final int nextSlotIndex;
        private final int prevSlotIndex;

        ShopType(int inventorySize) {
            this(inventorySize, inventorySize - 9 + 3, inventorySize - 9 + 4, inventorySize - 9 + 5);
        }

        ShopType(int inventorySize, int prevSlotIndex, int editSlotIndex, int nextSlotIndex) {
            this.inventorySize = inventorySize;
            this.prevSlotIndex = prevSlotIndex;
            this.editSlotIndex = editSlotIndex;
            this.nextSlotIndex = nextSlotIndex;
        }
    }

    private static double evaluateMultiplierExpression(String expression, Player player) {
        if (expression == null || expression.trim().isEmpty())
            return 1.0;
        ExpressionRegistry registry = CitizensAPI.getExpressionRegistry();
        if (registry != null && registry.isPossiblyExpression(expression)) {
            try {
                CompiledExpression compiled = registry.compile(expression);
                return sanitizeMultiplier(compiled.evaluateAsNumber(ExpressionScope.create(player)));
            } catch (ExpressionCompileException | RuntimeException e) {
                Messaging.debug("Failed to evaluate shop multiplier expression", expression, e.getMessage());
                return 1.0;
            }
        }
        String resolved = player != null ? Placeholders.replace(expression, player) : expression;
        Double parsed = Doubles.tryParse(resolved.trim());
        if (parsed != null)
            return sanitizeMultiplier(parsed);
        if (registry != null) {
            try {
                CompiledExpression compiled = registry.compile(registry.applyDefaultExpressionMarkup(resolved));
                return sanitizeMultiplier(compiled.evaluateAsNumber(ExpressionScope.create(player)));
            } catch (ExpressionCompileException | RuntimeException e) {
                Messaging.debug("Failed to evaluate shop multiplier expression", expression, e.getMessage());
            }
        }
        return 1.0;
    }

    /**
     * Formats a shop trade multiplier using US decimal formatting (e.g. {@code 1.0}, {@code 1.5}, {@code 0.75}).
     *
     * @param multiplier
     *            the multiplier value to format
     * @return the formatted multiplier string
     */
    public static String formatMultiplier(double multiplier) {
        return new DecimalFormat("0.0###", DecimalFormatSymbols.getInstance(Locale.US))
                .format(sanitizeMultiplier(multiplier));
    }

    private static double sanitizeMultiplier(double value) {
        return !Double.isFinite(value) || value < 0 ? 1.0 : value;
    }

    static {
        NPCShopAction.register(ItemAction.class, "items", new ItemActionGUI());
        NPCShopAction.register(PermissionAction.class, "permissions", new PermissionActionGUI());
        NPCShopAction.register(MoneyAction.class, "money", new MoneyActionGUI());
        NPCShopAction.register(CommandAction.class, "command", new CommandActionGUI());
        NPCShopAction.register(ExperienceAction.class, "experience", new ExperienceActionGUI());
        NPCShopAction.register(OpenShopAction.class, "open_shop", new OpenShopActionGUI());
        NPCShopAction.register(ConditionAction.class, "condition", new ConditionActionGUI());
    }
}
