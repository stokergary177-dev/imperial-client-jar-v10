package com.imperial.client.modules;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;

import java.util.List;

/**
 * Left click = spear. The moment you click, this swaps your hotbar to the best spear you carry (so the jab and
 * the Lunge enchantment fire), and once you stop clicking it puts you back on the slot you started from.
 *
 * Spears are found by item id ("..._spear"), so every material works. Best material wins (netherite first).
 * Hooks: MinecraftAttackMixin calls beforeAttack() right before the click is processed (so even the FIRST click
 * already uses the spear), the entity-attack event covers normal hits, and onTick covers a held button.
 * "Skip when mining" leaves your pickaxe alone while you are aiming at a block.
 */
public final class AutoSpear extends Module {
    public static boolean skipWhenMining = true;
    public static int holdTicks = 8; // ticks after you let go of the button before swapping back

    private static final List<String> TIERS = List.of("wooden", "stone", "golden", "copper", "iron", "diamond", "netherite");
    private static AutoSpear instance;
    private int previous = -1, swappedTo = -1, idle;

    public AutoSpear() { super("auto_spear", "AutoSpear", Category.COMBAT); instance = this; }
    @Override public boolean persist() { return false; }

    /** -1 = not a spear, otherwise 0 (wooden) .. 6 (netherite). */
    public static int tier(ItemStack s) {
        if (s.isEmpty()) return -1;
        String path = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        if (!path.endsWith("_spear")) return -1;
        return Math.max(0, TIERS.indexOf(path.substring(0, path.length() - 6)));
    }

    public static void register() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            Minecraft mc = Minecraft.getInstance();
            if (instance != null && instance.isEnabled() && level.isClientSide() && player == mc.player) instance.swapIn(mc);
            return InteractionResult.PASS;
        });
    }

    /** Called by MinecraftAttackMixin right before a left click is handled. */
    public static void beforeAttack(Minecraft mc) {
        if (instance != null && instance.isEnabled()) instance.swapIn(mc);
    }

    private void swapIn(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.screen != null || p.isDeadOrDying()) return;
        idle = 0;
        if (tier(p.getMainHandItem()) >= 0) return;
        if (skipWhenMining && mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK) return;
        int best = -1, bestTier = -1;
        for (int i = 0; i < 9; i++) {
            int t = tier(p.getInventory().getItem(i));
            if (t > bestTier) { bestTier = t; best = i; }
        }
        if (best == -1) return;
        if (previous == -1) previous = p.getInventory().getSelectedSlot();
        p.getInventory().setSelectedSlot(best);
        swappedTo = best;
    }

    private void restore(Minecraft mc) {
        if (mc != null && mc.player != null && previous != -1 && mc.player.getInventory().getSelectedSlot() == swappedTo)
            mc.player.getInventory().setSelectedSlot(previous);
        previous = -1;
        swappedTo = -1;
        idle = 0;
    }

    @Override protected void onDisable(Minecraft mc) { restore(mc); }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (swappedTo != -1) {
            if (p.getInventory().getSelectedSlot() != swappedTo) { previous = -1; swappedTo = -1; return; } // you scrolled yourself
            if (mc.options.keyAttack.isDown() || p.isUsingItem()) idle = 0;
            else if (++idle >= holdTicks) restore(mc);
            return;
        }
        if (mc.options.keyAttack.isDown()) swapIn(mc);
    }
}
