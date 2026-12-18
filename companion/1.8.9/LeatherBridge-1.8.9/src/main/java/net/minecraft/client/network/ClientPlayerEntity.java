package net.minecraft.client.network;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.HungerManager;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.client.input.Input;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.Collections;
import java.util.Collection;
import java.util.UUID;

public class ClientPlayerEntity {
    public Input input = new Input();

    public double getX() { return 0; }
    public double getY() { return 0; }
    public double getZ() { return 0; }
    public float getYaw() { return 0.0f; }
    public float getPitch() { return 0.0f; }
    public BlockPos getBlockPos() { return new BlockPos(0, 0, 0); }
    public Direction getHorizontalFacing() { return Direction.NORTH; }
    public ItemStack getMainHandStack() { return new ItemStack(); }
    public ItemStack getEquippedStack(EquipmentSlot slot) { return new ItemStack(); }
    public Collection<net.minecraft.entity.effect.StatusEffectInstance> getStatusEffects() { return Collections.emptyList(); }
    public UUID getUuid() { return UUID.randomUUID(); }
    public PlayerInventory getInventory() { return new PlayerInventory(); }
    public void sendMessage(Text message, boolean overlay) {}
    public void sendMessage(Text message) {}
    public boolean isSneaking() { return false; }
    public float distanceTo(Object entity) { return 0.0f; }
    public void setSprinting(boolean sprinting) {}
    public boolean isSprinting() { return false; }
    public boolean isUsingItem() { return false; }
    public HungerManager getHungerManager() { return new HungerManager(); }
}
