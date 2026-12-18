package net.citizensnpcs.trait.shop;

import java.util.function.Consumer;

import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.citizensnpcs.api.gui.InputMenus;
import net.citizensnpcs.api.gui.InventoryMenuPage;
import net.citizensnpcs.api.persistence.Persist;
import net.citizensnpcs.trait.ShopTrait.NPCShopStorage;
import net.citizensnpcs.util.InventoryMultiplexer;
import net.citizensnpcs.util.Util;

public class ExperienceAction extends NPCShopAction {
    @Persist
    public int exp;

    public ExperienceAction() {
    }

    public ExperienceAction(int cost) {
        exp = cost;
    }

    @Override
    public String describe() {
        return describe(1.0);
    }

    @Override
    public String describe(double multiplier) {
        int scaled = getScaledExp(multiplier);
        return scaled == 1 ? scaled + " level" : scaled + " levels";
    }

    @Override
    public int getMaxRepeats(Entity entity, InventoryMultiplexer inventory) {
        return getMaxRepeats(entity, inventory, 1.0);
    }

    @Override
    public int getMaxRepeats(Entity entity, InventoryMultiplexer inventory, double multiplier) {
        if (!(entity instanceof Player))
            return 0;

        int scaled = getScaledExp(multiplier);
        if (scaled <= 0)
            return -1;

        return ((Player) entity).getLevel() / scaled;
    }

    /**
     * Computes the scaled experience level cost for a single trade under the given multiplier.
     *
     * @param multiplier
     *            the trade cost multiplier
     * @return the scaled level cost, clamped to {@link Integer#MAX_VALUE}
     */
    public int getScaledExp(double multiplier) {
        if (exp <= 0 || multiplier == 0)
            return 0;
        if (!Double.isFinite(multiplier) || multiplier < 0)
            return exp;
        if (multiplier == 1.0)
            return exp;
        double scaled = exp * multiplier;
        if (!Double.isFinite(scaled) || scaled >= Integer.MAX_VALUE)
            return Integer.MAX_VALUE;
        return Math.max(1, (int) Math.round(scaled));
    }

    @Override
    public Transaction grant(NPCShopStorage storage, Entity entity, InventoryMultiplexer inventory, int repeats) {
        if (!(entity instanceof Player))
            return Transaction.fail();

        Player player = (Player) entity;
        int amount = exp * repeats;
        return Transaction.create(() -> true, () -> {
            player.setLevel(player.getLevel() + amount);
        }, () -> {
            player.setLevel(player.getLevel() - amount);
        });
    }

    @Override
    public Transaction take(NPCShopStorage storage, Entity entity, InventoryMultiplexer inventory, int repeats) {
        return take(storage, entity, inventory, repeats, 1.0);
    }

    @Override
    public Transaction take(NPCShopStorage storage, Entity entity, InventoryMultiplexer inventory, int repeats,
            double multiplier) {
        if (!(entity instanceof Player))
            return Transaction.fail();

        int scaled = getScaledExp(multiplier);
        if (scaled <= 0)
            return Transaction.success();
        long total = (long) scaled * repeats;
        if (total > Integer.MAX_VALUE)
            return Transaction.fail();

        Player player = (Player) entity;
        int amount = (int) total;
        return Transaction.create(() -> (player.getLevel() >= amount), () -> {
            player.setLevel(player.getLevel() - amount);
        }, () -> {
            player.setLevel(player.getLevel() + amount);
        });
    }

    public static class ExperienceActionGUI implements GUI {
        @Override
        public boolean canUse(HumanEntity entity) {
            return entity.hasPermission("citizens.npc.shop.editor.actions.edit-exp");
        }

        @Override
        public InventoryMenuPage createEditor(NPCShopAction previous, Consumer<NPCShopAction> callback) {
            ExperienceAction action = previous == null ? new ExperienceAction() : (ExperienceAction) previous;
            return InputMenus.filteredStringSetter(() -> Integer.toString(action.exp), s -> {
                try {
                    int result = Integer.parseInt(s);
                    if (result < 0)
                        return false;

                    action.exp = result;
                } catch (NumberFormatException nfe) {
                    return false;
                }
                callback.accept(action);
                return true;
            });
        }

        @Override
        public ItemStack createMenuItem(NPCShopAction previous) {
            String description = null;
            if (previous != null) {
                ExperienceAction old = (ExperienceAction) previous;
                description = old.describe();
            }
            return Util.createItem(Material.EXPERIENCE_BOTTLE, "XP Level", description);
        }

        @Override
        public boolean manages(NPCShopAction action) {
            return action instanceof ExperienceAction;
        }
    }
}