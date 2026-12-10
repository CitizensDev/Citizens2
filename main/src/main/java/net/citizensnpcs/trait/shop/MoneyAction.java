package net.citizensnpcs.trait.shop;

import java.util.function.Consumer;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.citizensnpcs.api.gui.InputMenus;
import net.citizensnpcs.api.gui.InventoryMenuPage;
import net.citizensnpcs.api.persistence.Persist;
import net.citizensnpcs.api.util.Messaging;
import net.citizensnpcs.trait.ShopTrait.NPCShopStorage;
import net.citizensnpcs.util.InventoryMultiplexer;
import net.citizensnpcs.util.Util;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;

public class MoneyAction extends NPCShopAction {
    @Persist
    public double money;

    public MoneyAction() {
    }

    public MoneyAction(double cost) {
        money = cost;
    }

    @Override
    public String describe() {
        return describe(1.0);
    }

    @Override
    public String describe(double multiplier) {
        double scaled = getScaledMoney(multiplier);
        if (!Double.isFinite(scaled)) {
            scaled = money;
        }
        Economy economy = Bukkit.getServicesManager().getRegistration(Economy.class).getProvider();
        return economy.format(scaled);
    }

    @Override
    public int getMaxRepeats(Entity entity, InventoryMultiplexer inventory) {
        return getMaxRepeats(entity, inventory, 1.0);
    }

    @Override
    public int getMaxRepeats(Entity entity, InventoryMultiplexer inventory, double multiplier) {
        if (!(entity instanceof Player))
            return -1;

        double unitCost = getScaledMoney(multiplier);
        if (!Double.isFinite(unitCost))
            return 0;
        if (unitCost <= 0)
            return -1;

        Economy economy = Bukkit.getServicesManager().getRegistration(Economy.class).getProvider();
        double possible = Math.floor(economy.getBalance((Player) entity) / unitCost);
        return possible >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(0, possible);
    }

    /**
     * Computes the scaled money cost for a single trade under the given multiplier.
     *
     * @param multiplier
     *            the trade cost multiplier
     * @return the scaled cost, {@code 0} if free, or {@link Double#NaN} if the multiplier is invalid
     */
    public double getScaledMoney(double multiplier) {
        if (!Double.isFinite(multiplier) || multiplier < 0)
            return Double.NaN;
        if (money <= 0 || multiplier == 0)
            return 0;
        return money * multiplier;
    }

    @Override
    public Transaction grant(NPCShopStorage storage, Entity entity, InventoryMultiplexer inventory, int repeats) {
        if (money <= 0)
            return Transaction.success();
        if (!(entity instanceof Player))
            return Transaction.fail();

        Economy economy = Bukkit.getServicesManager().getRegistration(Economy.class).getProvider();
        Player player = (Player) entity;
        double amount = money * repeats;

        return Transaction.create(() -> storage.isUnlimited() || storage.getBalance() - amount >= 0, () -> {
            EconomyResponse response = economy.depositPlayer(player, amount);
            if (response != null
                    && (response.type == ResponseType.FAILURE || response.type == ResponseType.NOT_IMPLEMENTED)) {
                Messaging.severe("Failed to deposit", amount, "to", player, "in NPC shop:", response.errorMessage);
            } else {
                storage.setBalance(storage.getBalance() - amount);
            }
        }, () -> {
            EconomyResponse response = economy.withdrawPlayer(player, amount);
            if (response != null
                    && (response.type == ResponseType.FAILURE || response.type == ResponseType.NOT_IMPLEMENTED)) {
                Messaging.severe("Failed to withdraw", amount, "from", player, "in NPC shop:", response.errorMessage);
            } else {
                storage.setBalance(storage.getBalance() + amount);
            }
        });
    }

    @Override
    public Transaction take(NPCShopStorage storage, Entity entity, InventoryMultiplexer inventory, int repeats) {
        return take(storage, entity, inventory, repeats, 1.0);
    }

    @Override
    public Transaction take(NPCShopStorage storage, Entity entity, InventoryMultiplexer inventory, int repeats,
            double multiplier) {
        double unitCost = getScaledMoney(multiplier);
        if (!Double.isFinite(unitCost))
            return Transaction.fail();
        if (unitCost <= 0)
            return Transaction.success();
        if (!(entity instanceof Player))
            return Transaction.fail();

        Economy economy = Bukkit.getServicesManager().getRegistration(Economy.class).getProvider();
        Player player = (Player) entity;
        double amount = unitCost * repeats;
        if (!Double.isFinite(amount))
            return Transaction.fail();

        return Transaction.create(() -> economy.has(player, amount), () -> {
            EconomyResponse response = economy.withdrawPlayer(player, amount);
            if (response != null
                    && (response.type == ResponseType.FAILURE || response.type == ResponseType.NOT_IMPLEMENTED)) {
                Messaging.severe("Failed to withdraw", amount, "from", player, "in NPC shop:", response.errorMessage);
            } else {
                storage.setBalance(storage.getBalance() + amount);
            }
        }, () -> {
            EconomyResponse response = economy.depositPlayer(player, amount);
            if (response != null
                    && (response.type == ResponseType.FAILURE || response.type == ResponseType.NOT_IMPLEMENTED)) {
                Messaging.severe("Failed to deposit", amount, "to", player, "in NPC shop:", response.errorMessage);
            } else {
                storage.setBalance(storage.getBalance() - amount);
            }
        });
    }

    public static class MoneyActionGUI implements GUI {
        private Boolean supported;

        public MoneyActionGUI() {
            try {
                Class.forName("net.milkbowl.vault.economy.Economy");
            } catch (ClassNotFoundException e) {
                supported = false;
            }
        }

        @Override
        public boolean canUse(HumanEntity entity) {
            return entity.hasPermission("citizens.npc.shop.editor.actions.edit-money");
        }

        @Override
        public InventoryMenuPage createEditor(NPCShopAction previous, Consumer<NPCShopAction> callback) {
            MoneyAction action = previous == null ? new MoneyAction() : (MoneyAction) previous;
            return InputMenus.filteredStringSetter(() -> Double.toString(action.money), s -> {
                if (s == null) {
                    action.money = 0;
                    return false;
                }
                try {
                    double result = Double.parseDouble(Messaging.stripColor(s));
                    if (result < 0)
                        return false;

                    action.money = result;
                } catch (NumberFormatException nfe) {
                    return false;
                }
                callback.accept(action);
                return true;
            });
        }

        @Override
        public ItemStack createMenuItem(NPCShopAction previous) {
            if (supported == null) {
                try {
                    supported = Bukkit.getServicesManager().getRegistration(Economy.class) != null
                            && Bukkit.getServicesManager().getRegistration(Economy.class).getProvider() != null;
                } catch (Throwable t) {
                    supported = false;
                    Messaging.severe("Error fetching shop economy provider, shop economy integration will not work:");
                    t.printStackTrace();
                }
            }
            if (!supported)
                return null;

            String description = null;
            if (previous != null) {
                MoneyAction old = (MoneyAction) previous;
                description = old.describe();
            }
            return Util.createItem(Material.GOLD_INGOT, "Money", description);
        }

        @Override
        public boolean manages(NPCShopAction action) {
            return action instanceof MoneyAction;
        }
    }
}