package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * MaceReach: long-range MACE SMASH, one self-contained file. Drop it next to your other modules and add
 * {@code new MaceReach()} to the MODULES list in ImperialClient. Nothing else to wire: it registers its own
 * keybind (through the module list) and its own command {@code /mreach range <blocks>} and {@code /mreach auto}.
 *
 * What one strike does (all inside a single tick):
 *   1. hop packets carry you next to the target (each hop stays under the server's per-packet movement allowance),
 *   2. a fake fall (up, then back down, never "on ground") AT THE TARGET so the mace hit counts as a full smash,
 *   3. the mace swing + attack packet (swaps to your hotbar mace for it and back),
 *   4. hop packets carry you straight back to where you really are. On your screen you never move.
 *
 * Trigger: left-click while aiming at a player (anything you can aim at in range), or with "auto" on it fires at the
 * nearest non-friend player in range every "cooldown" ticks.
 *
 * Hard limits, said straight: the target must exist in YOUR client's entity list, so the server must be sending you
 * that player (normally within its entity-tracking range, not 600 blocks away) unless something else loads them.
 * And the SERVER decides whether a far hit lands: a normal server rejects or rubber-bands long hops and far attacks.
 * It only works on servers that allow it, so test short (30-60) before trusting long. Range is capped at 600.
 */
public final class MaceReach extends Module {
    public static double range = 100;
    public static boolean auto = false;
    public static boolean playersOnly = true;
    public static int cooldownTicks = 10;
    public static int fallHeight = 9;          // fake fall at the target, up to 9 (kept to the safe 2-packet size)
    private static final double STAND_OFF = 2.0;
    private boolean wasDown;
    private int cd;

    public MaceReach() {
        super("mace_reach", "MaceReach", Category.COMBAT);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
                dispatcher.register(ClientCommandManager.literal("mreach")
                        .then(ClientCommandManager.literal("range").then(ClientCommandManager.argument("blocks", DoubleArgumentType.doubleArg(6, 600))
                                .executes(ctx -> { range = DoubleArgumentType.getDouble(ctx, "blocks");
                                    ctx.getSource().sendFeedback(net.minecraft.network.chat.Component.literal("[IMPERIAL] MaceReach range = " + range)); return 1; })))
                        .then(ClientCommandManager.literal("auto").executes(ctx -> { auto = !auto;
                            ctx.getSource().sendFeedback(net.minecraft.network.chat.Component.literal("[IMPERIAL] MaceReach auto " + (auto ? "ON" : "OFF"))); return 1; }))));
    }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.getConnection() == null || mc.screen != null) return;
        if (cd > 0) cd--;
        boolean down = mc.options.keyAttack.isDown();
        boolean pressed = down && !wasDown;
        wasDown = down;
        Entity t = null;
        if (auto) { if (cd == 0) t = nearest(mc); }
        else if (pressed) {
            if (mc.hitResult != null && mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.ENTITY) return;
            t = aimed(mc);
        }
        if (t != null) { strike(mc, t); cd = cooldownTicks; }
    }

    private Entity nearest(Minecraft mc) {
        var p = mc.player; Entity best = null; double bd = range * range;
        for (Entity e : mc.level.players()) {
            if (e == p || !e.isAlive() || e.isSpectator() || Friends.isFriend(e)) continue;
            double d = p.distanceToSqr(e);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    private Entity aimed(Minecraft mc) {
        var p = mc.player;
        Vec3 eye = p.getEyePosition(), end = eye.add(p.getViewVector(1f).scale(range));
        Entity best = null; double bd = Double.MAX_VALUE;
        List<Entity> cands = new ArrayList<>(mc.level.players());
        for (Entity e : cands) {
            if (e == p || !e.isAlive() || e.isSpectator() || Friends.isFriend(e)) continue;
            Optional<Vec3> hit = e.getBoundingBox().inflate(0.6).clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = eye.distanceToSqr(hit.get());
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    private static void strike(Minecraft mc, Entity t) {
        var p = mc.player; var conn = mc.getConnection();
        var inv = p.getInventory();
        int mace = -1;
        for (int i = 0; i < 9 && mace < 0; i++) if (inv.getItem(i).is(Items.MACE)) mace = i;
        if (mace < 0) { ImperialClient.notify(mc, "MaceReach: no mace in hotbar"); return; }

        Vec3 from = p.position(), line = t.position().subtract(from);
        double dist = line.length();
        Vec3 dir = dist < 1e-6 ? new Vec3(0, 0, 1) : line.scale(1.0 / dist);
        double trip = Math.max(0, dist - STAND_OFF);
        List<Vec3> stops = new ArrayList<>();
        double done = 0;
        for (int i = 1; done < trip - 1e-6; i++) {
            done = Math.min(trip, done + 0.95 * Math.sqrt(100.0 * i));
            stops.add(from.add(dir.scale(done)));
            if (i > 80) { ImperialClient.notify(mc, "MaceReach: too far for this server's hop limit"); return; }
        }
        for (Vec3 s : stops) {
            if (!mc.level.noCollision(p, p.getBoundingBox().move(s.x - from.x, s.y - from.y, s.z - from.z))) {
                ImperialClient.notify(mc, "MaceReach: path is blocked"); return;
            }
        }

        int orig = inv.getSelectedSlot();
        for (Vec3 s : stops) conn.send(new ServerboundMovePlayerPacket.Pos(s.x, s.y, s.z, false, false));
        Vec3 at = stops.isEmpty() ? from : stops.get(stops.size() - 1);

        // fake fall at the target: up then back down, never on ground
        double h = Math.min(Math.max(fallHeight, 4), 9);
        if (mc.level.noCollision(p, p.getBoundingBox().move(at.x - from.x, at.y - from.y + h, at.z - from.z))) {
            conn.send(new ServerboundMovePlayerPacket.Pos(at.x, at.y + h, at.z, false, false));
            conn.send(new ServerboundMovePlayerPacket.Pos(at.x, at.y, at.z, false, false));
        }

        // mace in hand (server sees the slot change), then the hit straight as packets so MaceSmash does not fire at home
        conn.send(new ServerboundSetCarriedItemPacket(mace));
        conn.send(ServerboundInteractPacket.createAttackPacket(t, p.isShiftKeyDown()));
        conn.send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
        conn.send(new ServerboundSetCarriedItemPacket(orig));
        p.swing(InteractionHand.MAIN_HAND);

        for (int i = stops.size() - 2; i >= 0; i--) {
            Vec3 s = stops.get(i);
            conn.send(new ServerboundMovePlayerPacket.Pos(s.x, s.y, s.z, false, false));
        }
        conn.send(new ServerboundMovePlayerPacket.Pos(from.x, from.y, from.z, p.onGround(), p.horizontalCollision));
    }
}
