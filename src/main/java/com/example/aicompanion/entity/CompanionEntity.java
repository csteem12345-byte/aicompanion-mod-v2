package com.example.aicompanion.entity;

import com.example.aicompanion.agent.Agent;
import com.example.aicompanion.ai.CompanionConfig;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.ai.goal.*;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.world.World;

import java.util.*;
import java.util.function.Predicate;

public class CompanionEntity extends PathAwareEntity {
    private UUID ownerId;
    public final SimpleInventory inventory = new SimpleInventory(36);
    private final Agent agent;

    public CompanionEntity(EntityType<? extends PathAwareEntity> type, World world) {
        super(type, world);
        this.setPersistent();
        this.setCustomName(Text.literal(CompanionConfig.get().companionName));
        this.setCustomNameVisible(true);
        this.setPathfindingPenalty(net.minecraft.entity.ai.pathing.PathNodeType.WATER, 0.0F);
        this.agent = new Agent(this);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return PathAwareEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 20.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.3)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 2.0)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 32.0);
    }

    @Override
    protected void initGoals() {
        this.goalSelector.add(0, new SwimGoal(this));
        this.goalSelector.add(1, new MeleeAttackGoal(this, 1.2, true));
        this.goalSelector.add(5, new LookAtEntityGoal(this, PlayerEntity.class, 8.0F));
        this.goalSelector.add(6, new LookAroundGoal(this));
        this.targetSelector.add(1, new ActiveTargetGoal<>(this, HostileEntity.class, true));
        this.targetSelector.add(2, new RevengeGoal(this));
    }

    public Agent getAgent() { return agent; }

    public void setOwner(PlayerEntity p) { this.ownerId = p.getUuid(); }
    public UUID getOwnerId() { return ownerId; }

    public PlayerEntity getOwner() {
        return ownerId == null ? null : getWorld().getPlayerByUuid(ownerId);
    }

    @Override
    public void tick() {
        super.tick();
        if (!getWorld().isClient()) {
            if (age % 100 == 0 && getHealth() < getMaxHealth()) heal(1.0f);
            if (age % 4 == 0) pickupItems();
            agent.tick();
        }
    }

    // ------------------------------------------------------------ инвентарь

    private void pickupItems() {
        List<ItemEntity> items = getWorld().getEntitiesByClass(ItemEntity.class,
                getBoundingBox().expand(2.0, 1.0, 2.0),
                e -> e.isAlive() && !e.getCommandTags().contains("companion_drop"));
        boolean any = false;
        for (ItemEntity e : items) {
            ItemStack stack = e.getStack();
            if (stack.isEmpty()) continue;
            ItemStack rest = inventory.addStack(stack.copy());
            if (rest.isEmpty()) {
                e.discard();
            } else {
                e.setStack(rest);
            }
            any = true;
        }
        if (any) autoArmor();
    }

    public int countItem(Item item) {
        int n = 0;
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (!s.isEmpty() && s.isOf(item)) n += s.getCount();
        }
        return n;
    }

    public boolean removeItem(Item item, int amount) {
        if (countItem(item) < amount) return false;
        int left = amount;
        for (int i = 0; i < inventory.size() && left > 0; i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty() || !s.isOf(item)) continue;
            int take = Math.min(left, s.getCount());
            s.decrement(take);
            left -= take;
            if (s.isEmpty()) inventory.setStack(i, ItemStack.EMPTY);
        }
        return true;
    }

    /** Кладёт в инвентарь, остаток выбрасывает под ноги. */
    public void giveToSelf(ItemStack stack) {
        ItemStack rest = inventory.addStack(stack);
        if (!rest.isEmpty()) dropStack(rest);
        autoArmor();
    }

    public String inventorySummary() {
        Map<String, Integer> m = new TreeMap<>();
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty()) continue;
            m.merge(Registries.ITEM.getId(s.getItem()).getPath(), s.getCount(), Integer::sum);
        }
        if (m.isEmpty()) return "пусто";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> en : m.entrySet()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(en.getKey()).append(" x").append(en.getValue());
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ экипировка

    public void setHand(ItemStack stack) {
        if (stack.isEmpty()) {
            if (!getMainHandStack().isEmpty()) equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        } else if (!getMainHandStack().isOf(stack.getItem())) {
            equipStack(EquipmentSlot.MAINHAND, new ItemStack(stack.getItem()));
        }
    }

    /** Лучший инструмент из инвентаря для ломания блока (или EMPTY — рукой). */
    public ItemStack bestToolFor(BlockState st) {
        ItemStack best = ItemStack.EMPTY;
        float bestScore = 0.9f;
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty()) continue;
            float speed = s.getMiningSpeedMultiplier(st);
            boolean suitable = s.isSuitableFor(st);
            if (speed <= 1.0f && !suitable) continue;
            float score = speed + (suitable ? 1000f : 0f);
            if (score > bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return best;
    }

    private static double weaponScore(ItemStack s) {
        String path = Registries.ITEM.getId(s.getItem()).getPath();
        double type;
        if (path.endsWith("_sword")) type = 10;
        else if (path.endsWith("_axe")) type = 6;
        else if (path.endsWith("_pickaxe") || path.endsWith("_shovel")) type = 2;
        else return 0;
        double tier = 1;
        if (path.startsWith("netherite")) tier = 5;
        else if (path.startsWith("diamond")) tier = 4;
        else if (path.startsWith("iron")) tier = 3;
        else if (path.startsWith("stone")) tier = 2;
        else if (path.startsWith("golden")) tier = 1.5;
        return type + tier;
    }

    public void equipBestWeapon() {
        ItemStack best = ItemStack.EMPTY;
        double bs = 0;
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty()) continue;
            double sc = weaponScore(s);
            if (sc > bs) { bs = sc; best = s; }
        }
        setHand(best);
    }

    public void autoArmor() {
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty() || !(s.getItem() instanceof ArmorItem armor)) continue;
            EquipmentSlot slot = armor.getSlotType();
            if (!getEquippedStack(slot).isEmpty()) continue;
            equipStack(slot, s.copy());
            setEquipmentDropChance(slot, 1.0f);
            inventory.setStack(i, ItemStack.EMPTY);
        }
    }

    // ------------------------------------------------------------ жизнь и смерть

    @Override
    public void onDeath(DamageSource source) {
        if (!getWorld().isClient()) {
            for (int i = 0; i < inventory.size(); i++) {
                ItemStack s = inventory.getStack(i);
                if (!s.isEmpty()) dropStack(s.copy());
            }
            inventory.clear();
            PlayerEntity o = getOwner();
            if (o != null) {
                o.sendMessage(Text.literal(getName().getString() + " погиб. Вещи выпали на месте смерти. /companion spawn — вернуть."), false);
            }
        }
        super.onDeath(source);
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        if (ownerId != null) nbt.putUuid("Owner", ownerId);
        nbt.put("Inv", inventory.toNbtList(getWorld().getRegistryManager()));
        nbt.putString("Goal", agent.getGoal());
        nbt.putString("Notes", agent.getNotes());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.containsUuid("Owner")) ownerId = nbt.getUuid("Owner");
        if (nbt.contains("Inv")) {
            NbtList list = nbt.getList("Inv", 10);
            inventory.readNbtList(list, getWorld().getRegistryManager());
        }
        agent.restore(nbt.getString("Goal"), nbt.getString("Notes"));
    }

    @Override
    public boolean canImmediatelyDespawn(double d) { return false; }
}
