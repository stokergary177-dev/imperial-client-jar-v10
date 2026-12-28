package com.imperial.client.modules;

import com.imperial.client.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/**
 * Dual-hand totem break: mace in your MAIN hand, spear in your OFF hand, both fired in the same tick - the
 * right-click fires the spear's Lunge off-hand, the mace lands as a normal melee hit right after.
 *
 * Sets that hand arrangement up itself (moves a spear into your off-hand like pressing F would, keeps the mace
 * selected) and keeps it that way. MaceSmash's fake-fall packets supply the smash bonus, so no elytra or wind
 * charge is needed. Targets the nearest enemy in range, no aiming needed.
 *
 * Works WITHOUT a spear too: with only a mace it just does the fake-fall mace smash on its own.
 * See Nutcracker for the newer spear-then-mace attribute-swap version.
 */
public final class TotemBreak extends Module {
    public static double range = 4.0;
    public static int cooldownTicks = 10; // don't re-fire on the same target every single tick

    private int cooldown;

    public TotemBreak() { super("totem_break", "TotemBreak", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null) return;
        if (cooldown > 0) { cooldown--; return; }

        Player target = findTarget(mc, p);
        if (target == null) return;

        int state = setup(mc, p); // -1 no mace, 0 mace only, 1 mace + spear
        if (state < 0) return;

        MaceSmash.trigger(mc); // fake-fall packet trick
        if (state == 1) {
            mc.gameMode.useItem(p, InteractionHand.OFF_HAND); // spear's Lunge, off-hand
            p.swing(InteractionHand.OFF_HAND);
        }
        mc.gameMode.attack(p, target); // mace melee, main hand, same tick
        p.swing(InteractionHand.MAIN_HAND);

        cooldown = cooldownTicks;
    }

    private Player findTarget(Minecraft mc, Player p) {
        Player target = null;
        double bestD = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < bestD) { bestD = d; target = o; }
        }
        return target;
    }

    /** Main hand = mace; off hand = spear if you have one. -1 = no mace, 0 = mace only, 1 = mace + spear. */
    private int setup(Minecraft mc, Player p) {
        boolean offIsSpear = AutoSpear.tier(p.getOffhandItem()) >= 0;
        var inv = p.getInventory();
        int maceSlot = -1, spearSlot = -1, bestSpearTier = -1;
        for (int i = 0; i < 9; i++) {
            var item = inv.getItem(i);
            if (item.is(Items.MACE)) maceSlot = i;
            if (!offIsSpear) {
                int t = AutoSpear.tier(item);
                if (t > bestSpearTier) { bestSpearTier = t; spearSlot = i; }
            }
        }
        if (maceSlot == -1) return -1;
        boolean hasSpear = offIsSpear || spearSlot != -1;

        var conn = mc.getConnection();
        if (!offIsSpear && spearSlot != -1) {
            var spear = inv.getItem(spearSlot);
            var off = p.getOffhandItem();
            // select the spear, "press F" to swap it to off-hand, exactly like the keybind would
            inv.setSelectedSlot(spearSlot);
            conn.send(new ServerboundSetCarriedItemPacket(spearSlot));
            conn.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
            // mirror it locally now so the rest of this tick already sees the spear in your off-hand
            inv.setItem(spearSlot, off);
            p.setItemInHand(InteractionHand.OFF_HAND, spear);
        }
        inv.setSelectedSlot(maceSlot);
        conn.send(new ServerboundSetCarriedItemPacket(maceSlot));
        return hasSpear ? 1 : 0;
    }
}
