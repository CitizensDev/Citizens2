package net.citizensnpcs.nms.v26_4_R1.entity;

import java.lang.reflect.Constructor;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;

import net.citizensnpcs.Settings.Setting;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.nms.v26_4_R1.util.NMSImpl;
import net.citizensnpcs.nms.v26_4_R1.util.PitchableLookControl;
import net.citizensnpcs.npc.AbstractEntityController;
import net.citizensnpcs.trait.ScoreboardTrait;
import net.citizensnpcs.util.NMS;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.level.Level;

public abstract class MobEntityController extends AbstractEntityController {
    private final Class<?> bukkitClazz;
    private final Class<?> clazz;
    private final EntityType<?> type;

    protected MobEntityController(Class<?> clazz, Class<?> bukkitClazz, EntityType<?> type) {
        NMS.registerEntityClass(clazz, type);
        this.clazz = clazz;
        this.bukkitClazz = bukkitClazz;
        this.type = type;
    }

    private CraftEntity createBukkitEntityFromClass(Object... args) {
        try {
            Constructor<?> constructor = CONSTRUCTOR_CACHE.get(bukkitClazz);
            if (constructor == null) {
                try {
                    CONSTRUCTOR_CACHE.put(bukkitClazz, constructor = bukkitClazz.getConstructor(clazz));
                } catch (Exception ex) {
                    throw new IllegalStateException("unable to find an entity constructor for " + bukkitClazz);
                }
            }
            return (CraftEntity) constructor.newInstance(args);
        } catch (Exception ex) {
            ex.printStackTrace();
            return null;
        }
    }

    @Override
    protected Entity createEntity(Location at, NPC npc) {
        net.minecraft.world.entity.Entity entity = createEntityFromClass(type, ((CraftWorld) at.getWorld()).getHandle(),
                npc);
        if (bukkitClazz != null) {
            NMSImpl.setBukkitEntity(entity, createBukkitEntityFromClass(entity));
        }
        NMSImpl.clearFluidTracker(npc, entity);
        if (entity instanceof Mob) {
            NMSImpl.clearGoals(npc, (Mob) entity);
            Mob mob = (Mob) entity;
            if (mob.getLookControl().getClass() == LookControl.class) {
                NMSImpl.setLookControl(mob, new PitchableLookControl(mob));
            }
        }
        entity.absSnapTo(at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch());
        if (npc != null) {
            // entity.onGround isn't updated right away - we approximate here so
            // that things like pathfinding still work *immediately* after spawn.
            org.bukkit.Material beneath = at.getBlock().getRelative(BlockFace.DOWN).getType();
            if (beneath.isSolid()) {
                entity.setOnGround(true);
            }
            entity.setUUID(npc.getUniqueId());
            if (Setting.USE_SCOREBOARD_TEAMS.asBoolean()) {
                npc.getOrAddTrait(ScoreboardTrait.class).createTeam(npc.getUniqueId().toString());
            }
        }
        return entity.getBukkitEntity();
    }

    private net.minecraft.world.entity.Entity createEntityFromClass(Object... args) {
        try {
            return (net.minecraft.world.entity.Entity) getConstructor(clazz).newInstance(args);
        } catch (Exception ex) {
            ex.printStackTrace();
            return null;
        }
    }

    private static Constructor<?> getConstructor(Class<?> clazz) {
        Constructor<?> constructor = CONSTRUCTOR_CACHE.get(clazz);
        if (constructor != null)
            return constructor;
        try {
            CONSTRUCTOR_CACHE.put(clazz, constructor = clazz.getConstructor(EntityType.class, Level.class, NPC.class));
            return constructor;
        } catch (Exception ex) {
            throw new IllegalStateException("unable to find an entity constructor for " + clazz);
        }
    }

    private static final Map<Class<?>, Constructor<?>> CONSTRUCTOR_CACHE = Collections
            .synchronizedMap(new WeakHashMap<>());
}