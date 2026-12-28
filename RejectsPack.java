package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A pack of utility cheats in the style of the big Meteor addons (Rejects / Wurst-type lists). Written fresh for this
 * client; addons themselves are built against Meteor's own API so they cannot be loaded here.
 *   AutoClicker  - attacks whatever you are aiming at the moment the weapon is fully recharged.
 *   Parkour      - jumps for you at the edge of a block.
 *   FastLadder   - climb ladders / vines much faster.
 *   AutoFish     - holds a fishing rod: reels in on a bite, recasts.
 *   AutoPot      - throws a splash potion at your feet when health is low.
 *   PlayerLogout - disconnects when a non-friend player comes within range.
 *   Twerk        - spams sneak.
 */
public final class RejectsPack {
    private RejectsPack() {}

    public static final class AutoClicker extends Module {
        public static boolean always = false; // false = only while attack is held
        public AutoClicker() { super("auto_clicker", "AutoClicker", Category.COMBAT); }
        @Override public boolean persist() { return false; }
        @Override public void onTick(Minecraft mc) {
            var p = mc.player;
            if (p == null || mc.gameMode == null || mc.screen != null) return;
            if (!always && !mc.options.keyAttack.isDown()) return;
            if (mc.hitResult == null || mc.hitResult.getType() != HitResult.Type.ENTITY) return;
            if (p.getAttackStrengthScale(0f) < 0.95f) return;
            var e = ((net.minecraft.world.phys.EntityHitResult) mc.hitResult).getEntity();
            if (Friends.isFriend(e)) return;
            mc.gameMode.attack(p, e);
            p.swing(InteractionHand.MAIN_HAND);
        }
    }

    public static final class Parkour extends Module {
        private boolean forced;
        public Parkour() { super("parkour", "Parkour", Category.MOVEMENT); }
        @Override protected void onDisable(Minecraft mc) { if (forced && mc != null) mc.options.keyJump.setDown(false); forced = false; }
        @Override public void onTick(Minecraft mc) {
            var p = mc.player;
            if (p == null || mc.level == null || mc.screen != null) return;
            if (forced) { mc.options.keyJump.setDown(false); forced = false; return; }
            if (!p.onGround() || p.isShiftKeyDown() || p.isInWater()) return;
            if (mc.level.noCollision(p, p.getBoundingBox().move(0, -0.6, 0))) { mc.options.keyJump.setDown(true); forced = true; }
        }
    }

    public static final class FastLadder extends Module {
        public static double speed = 0.35;
        public FastLadder() { super("fast_ladder", "FastLadder", Category.MOVEMENT); }
        @Override public void onTick(Minecraft mc) {
            var p = mc.player;
            if (p == null || !p.onClimbable()) return;
            if (mc.options.keyUp.isDown() && p.horizontalCollision || mc.options.keyJump.isDown()) {
                Vec3 v = p.getDeltaMovement();
                p.setDeltaMovement(v.x, speed, v.z);
            }
        }
    }

    public static final class AutoFish extends Module {
        private int recast = -1, settle;
        public AutoFish() { super("auto_fish", "AutoFish", Category.PLAYER); }
        @Override public void onTick(Minecraft mc) {
            var p = mc.player;
            if (p == null || mc.gameMode == null || mc.screen != null) return;
            InteractionHand h = p.getMainHandItem().is(Items.FISHING_ROD) ? InteractionHand.MAIN_HAND
                    : p.getOffhandItem().is(Items.FISHING_ROD) ? InteractionHand.OFF_HAND : null;
            if (h == null) return;
            if (recast > 0 && --recast == 0) { mc.gameMode.useItem(p, h); recast = -1; settle = 30; return; }
            if (recast > 0) return;
            if (settle > 0) { settle--; return; }
            var hook = p.fishing;
            if (hook == null) { recast = 10; return; }
            if (hook.getDeltaMovement().y < -0.12 && hook.isInWater()) { // a bite pulls the bobber down
                mc.gameMode.useItem(p, h);
                p.swing(h);
                recast = 12;
            }
        }
    }

    public static final class AutoPot extends Module {
        public static double health = 10.0;
        private int cd;
        public AutoPot() { super("auto_pot", "AutoPot", Category.COMBAT); }
        @Override public void onTick(Minecraft mc) {
            var p = mc.player;
            if (p == null || mc.gameMode == null || mc.getConnection() == null || p.isDeadOrDying()) return;
            if (cd > 0) { cd--; return; }
            if (p.getHealth() > health) return;
            var inv = p.getInventory();
            int slot = -1;
            for (int i = 0; i < 9 && slot < 0; i++) if (inv.getItem(i).is(Items.SPLASH_POTION)) slot = i;
            if (slot < 0) return;
            int orig = inv.getSelectedSlot(); float pitch = p.getXRot();
            p.setXRot(90f);
            inv.setSelectedSlot(slot);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
            mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            p.swing(InteractionHand.MAIN_HAND);
            inv.setSelectedSlot(orig);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(orig));
            p.setXRot(pitch);
            cd = 25;
        }
    }

    public static final class PlayerLogout extends Module {
        public static double range = 60.0;
        public PlayerLogout() { super("player_logout", "PlayerLogout", Category.PLAYER); }
        @Override public boolean persist() { return false; }
        @Override public void onTick(Minecraft mc) {
            var p = mc.player;
            if (p == null || mc.level == null || mc.getConnection() == null) return;
            for (Player o : mc.level.players()) {
                if (o == p || o.isSpectator() || Friends.isFriend(o) || p.distanceTo(o) > range) continue;
                String n = o.getGameProfile().name();
                setEnabled(false);
                mc.getConnection().getConnection().disconnect(Component.literal("[IMPERIAL] PlayerLogout: " + n + " came within " + (int) p.distanceTo(o) + " blocks"));
                return;
            }
        }
    }

    public static final class Twerk extends Module {
        private int t;
        public Twerk() { super("twerk", "Twerk", Category.PLAYER); }
        @Override protected void onDisable(Minecraft mc) { if (mc != null && mc.options != null) mc.options.keyShift.setDown(false); }
        @Override public void onTick(Minecraft mc) {
            if (mc.player == null || mc.screen != null) return;
            mc.options.keyShift.setDown((t++ / 2) % 2 == 0);
        }
    }

    public static final class Jetpack extends Module {
        public static double thrust = 0.12;
        public Jetpack() { super("jetpack", "Jetpack", Category.MOVEMENT); }
        @Override public boolean persist() { return false; }
        @Override public void onTick(Minecraft mc) {
            var p = mc.player;
            if (p == null || mc.screen != null || !mc.options.keyJump.isDown()) return;
            Vec3 v = p.getDeltaMovement();
            p.setDeltaMovement(v.x, Math.min(1.0, v.y + thrust), v.z);
        }
    }

    public static final class NoJumpDelay extends Module {
        public NoJumpDelay() { super("no_jump_delay", "NoJumpDelay", Category.MOVEMENT); }
        private java.lang.reflect.Field f; private boolean tried;
        @Override public void onTick(Minecraft mc) {
            if (mc.player == null) return;
            if (!tried) {
                tried = true;
                for (Class<?> c = mc.player.getClass(); c != null && f == null; c = c.getSuperclass()) {
                    try { f = c.getDeclaredField("noJumpDelay"); f.setAccessible(true); } catch (Throwable ignored) {}
                }
                if (f == null) ImperialClient.notify(mc, "NoJumpDelay: field not found in this version");
            }
            try { if (f != null) f.setInt(mc.player, 0); } catch (Throwable ignored) {}
        }
    }

    public static final class Boost extends Module {
        public static double power = 1.6;
        public Boost() { super("boost", "Boost", Category.MOVEMENT); }
        @Override public boolean persist() { return false; }
        @Override protected void onEnable(Minecraft mc) {
            var p = mc.player;
            if (p != null) {
                Vec3 look = p.getViewVector(1f);
                p.setDeltaMovement(look.x * power, Math.max(0.2, look.y * power), look.z * power);
            }
            setEnabled(false); // one shot: bind a key and tap it
        }
    }

    public static final class AutoExtinguish extends Module {
        private int cd;
        public AutoExtinguish() { super("auto_extinguish", "AutoExtinguish", Category.PLAYER); }
        @Override public void onTick(Minecraft mc) {
            var p = mc.player;
            if (p == null || mc.gameMode == null || mc.getConnection() == null) return;
            if (cd > 0) { cd--; return; }
            if (!p.isOnFire() || p.isInWater()) return;
            var inv = p.getInventory();
            int slot = -1;
            for (int i = 0; i < 9 && slot < 0; i++) if (inv.getItem(i).is(Items.WATER_BUCKET)) slot = i;
            if (slot < 0) return;
            int orig = inv.getSelectedSlot(); float pitch = p.getXRot();
            p.setXRot(90f);
            inv.setSelectedSlot(slot);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
            mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            inv.setSelectedSlot(orig);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(orig));
            p.setXRot(pitch);
            cd = 40; // pick the water back up yourself, or let this refire
        }
    }

    public static final class SilentDisconnect extends Module {
        public SilentDisconnect() { super("silent_disconnect", "SilentDisconnect", Category.PLAYER); }
        @Override public boolean persist() { return false; }
        @Override protected void onEnable(Minecraft mc) {
            if (mc.getConnection() != null) mc.getConnection().getConnection().disconnect(Component.literal(""));
            setEnabled(false);
        }
    }

    public static final class GamemodeNotifier extends Module {
        private final java.util.Map<java.util.UUID, net.minecraft.world.level.GameType> last = new java.util.HashMap<>();
        public GamemodeNotifier() { super("gamemode_notifier", "GamemodeNotifier", Category.PLAYER); }
        @Override protected void onEnable(Minecraft mc) { last.clear(); }
        @Override public void onTick(Minecraft mc) {
            var conn = mc.getConnection();
            if (conn == null || mc.player == null) return;
            for (var info : conn.getOnlinePlayers()) {
                var gm = info.getGameMode();
                var old = last.put(info.getProfile().id(), gm);
                if (old != null && old != gm) ImperialClient.notify(mc, info.getProfile().name() + " -> " + gm.getName());
            }
        }
    }

    public static final class BlockIn extends Module {
        private static final net.minecraft.core.Direction[] SIDES = {net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST};
        public BlockIn() { super("block_in", "BlockIn", Category.COMBAT); }
        @Override public boolean persist() { return false; }
        @Override protected void onEnable(Minecraft mc) {
            var p = mc.player;
            if (p == null || mc.gameMode == null || mc.getConnection() == null) { setEnabled(false); return; }
            var inv = p.getInventory();
            int slot = -1;
            for (int i = 0; i < 9 && slot < 0; i++) if (inv.getItem(i).is(Items.OBSIDIAN)) slot = i;
            if (slot < 0) { ImperialClient.notify(mc, "BlockIn: no obsidian in hotbar"); setEnabled(false); return; }
            int orig = inv.getSelectedSlot();
            inv.setSelectedSlot(slot);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
            var feet = p.blockPosition();
            for (int h = 0; h < 2; h++) for (var d : SIDES) {
                var pos = feet.relative(d).above(h);
                if (!mc.level.getBlockState(pos).canBeReplaced()) continue;
                // click the block under the spot (or the one we just placed below it)
                var support = pos.below();
                if (mc.level.getBlockState(support).canBeReplaced()) continue;
                mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new net.minecraft.world.phys.BlockHitResult(
                        Vec3.atCenterOf(support).add(0, 0.5, 0), net.minecraft.core.Direction.UP, support, false));
            }
            var top = feet.above(2);
            if (mc.level.getBlockState(top).canBeReplaced() && !mc.level.getBlockState(feet.above(1).relative(SIDES[0])).canBeReplaced())
                mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new net.minecraft.world.phys.BlockHitResult(
                        Vec3.atCenterOf(feet.above(1).relative(SIDES[0])).add(0, 0.5, 0), net.minecraft.core.Direction.UP, feet.above(1).relative(SIDES[0]), false));
            inv.setSelectedSlot(orig);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(orig));
            setEnabled(false);
        }
    }
}
