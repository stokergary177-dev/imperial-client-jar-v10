package com.imperial.client.modules;

import com.imperial.client.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.Map;

/**
 * Nutcracker: spear + mace + attribute swap, all in ONE tick, fully automatic.
 *
 * Each time it fires (no clicking, no aiming, nearest enemy in range) it does this back-to-back:
 *   1. hotbar -> best spear, hit #1 (takes them down to / through the totem)
 *   2. hotbar -> mace (the attribute swap, so the server works out hit #2 with the mace in hand)
 *   3. fake-fall packets (MaceSmash trick, at Nutcracker's own height) so hit #2 is a full smash
 *   4. hit #2 with the mace (the kill: lands on the 1 HP + absorption they have right after the pop)
 *   5. hotbar -> back to the slot you started on
 *
 * The spear goes FIRST on purpose: after a hit the target is invulnerable for ~10 ticks and only damage ABOVE
 * the previous hit gets through, so the small hit has to come first and the big smash second.
 *
 * Pop follow-up: it also watches for totem pops. The tick it sees one (they held a totem, now don't, and sit
 * at ~1 HP) it attribute-swaps to the mace and smashes straight away, and once more ~10 ticks later (when the
 * hit-invulnerability has run out) if they are somehow still up.
 *
 * Needs a mace AND a spear in the hotbar. Does nothing otherwise.
 */
public final class Nutcracker extends Module {
    public static double range = 4.0;
    public static int cooldownTicks = 4;      // minimum gap between combos; 1 = every tick
    public static int fallHeight = 22;        // fake fall for the mace hit (4-22). Max = hardest hit.
    public static boolean onlyTotem = false;  // true = only fire at players actually holding a totem
    public static boolean popFollowUp = true; // smash again the instant a totem pop is seen

    private int cooldown;
    private final Map<Integer, Boolean> hadTotem = new HashMap<>();
    private Player popTarget;
    private int popAge;

    public Nutcracker() { super("nutcracker", "Nutcracker", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null) return;
        if (mc.screen != null || !p.isAlive()) return;
        if (popFollowUp) watchPops(mc, p);
        if (cooldown > 0) { cooldown--; return; }

        Player target = findTarget(mc, p);
        if (target == null) return;

        var inv = p.getInventory();
        int maceSlot = -1, spearSlot = -1, bestTier = -1;
        for (int i = 0; i < 9; i++) {
            var item = inv.getItem(i);
            if (item.is(Items.MACE)) maceSlot = i;
            int t = AutoSpear.tier(item);
            if (t > bestTier) { bestTier = t; spearSlot = i; }
        }
        if (maceSlot == -1 || spearSlot == -1) return;

        int original = inv.getSelectedSlot();

        // 1) spear hit. attack() syncs the selected slot to the server right before its attack packet.
        inv.setSelectedSlot(spearSlot);
        mc.gameMode.attack(p, target);
        p.swing(InteractionHand.MAIN_HAND);

        // 2) attribute swap to the mace, same tick
        inv.setSelectedSlot(maceSlot);

        // 3) fake fall so hit #2 carries the smash bonus (sent before the attack packet)
        MaceSmash.trigger(mc, fallHeight);

        // 4) mace hit
        mc.gameMode.attack(p, target);
        p.swing(InteractionHand.MAIN_HAND);

        // 5) back to what you were holding, server told in the same tick
        inv.setSelectedSlot(original);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(original));

        cooldown = Math.max(0, cooldownTicks - 1);
    }

    /** Totem pop watcher: held a totem last tick, none now, ~1 HP => popped. Smash immediately, again at +10 ticks. */
    private void watchPops(Minecraft mc, LocalPlayer p) {
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || Friends.isFriend(o)) continue;
            boolean has = holdsTotem(o);
            Boolean was = hadTotem.put(o.getId(), has);
            if (was != null && was && !has && o.isAlive() && o.getHealth() <= 2.0f && p.distanceToSqr(o) <= range * range) {
                popTarget = o;
                popAge = 0;
            }
        }
        if (popTarget == null) return;
        if (!popTarget.isAlive() || p.distanceToSqr(popTarget) > range * range || popAge > 10) { popTarget = null; return; }
        if (popAge == 0 || popAge == 10) maceHit(mc, p, popTarget);
        popAge++;
    }

    /** One attribute-swapped mace hit with the fake fall, hotbar restored in the same tick. */
    private void maceHit(Minecraft mc, LocalPlayer p, Player target) {
        var inv = p.getInventory();
        int maceSlot = -1;
        for (int i = 0; i < 9; i++) if (inv.getItem(i).is(Items.MACE)) { maceSlot = i; break; }
        if (maceSlot == -1) return;
        int original = inv.getSelectedSlot();
        inv.setSelectedSlot(maceSlot);
        MaceSmash.trigger(mc, fallHeight);
        mc.gameMode.attack(p, target);
        p.swing(InteractionHand.MAIN_HAND);
        inv.setSelectedSlot(original);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(original));
    }

    private Player findTarget(Minecraft mc, Player p) {
        Player target = null;
        double bestD = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            if (onlyTotem && !holdsTotem(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < bestD) { bestD = d; target = o; }
        }
        return target;
    }

    private static boolean holdsTotem(Player o) {
        return o.getOffhandItem().is(Items.TOTEM_OF_UNDYING) || o.getMainHandItem().is(Items.TOTEM_OF_UNDYING);
    }
}
