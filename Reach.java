package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Long-range hits. Left click while aiming AT someone beyond normal reach (and nothing in normal reach): the client
 * sends a short chain of position packets that carry you next to them, hits, then carries you straight back to
 * where you really are. On your screen you never move.
 *
 * Same trick as Clip/MaceSmash: the server lets the Nth move packet of a tick travel about sqrt(100*N) blocks, so the
 * trip is cut into hops that each stay under that. It needs free space at every stop (the server snaps you back if a
 * hop ends inside a block), so it checks the whole path first and does nothing if it is blocked. "Range" is how far
 * away a target can be; the farther, the more packets per hit.
 */
public final class Reach extends Module {
    public static double range = 30;
    public static boolean playersOnly = true;
    private static final double STAND_OFF = 2.5; // you stop this far short of the target

    private boolean wasDown;

    public Reach() { super("reach", "Reach", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        boolean down = mc.options.keyAttack.isDown();
        boolean pressed = down && !wasDown;
        wasDown = down;
        if (!pressed || mc.screen != null || mc.gameMode == null || mc.getConnection() == null) return;
        if (mc.hitResult != null && mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.ENTITY) return; // normal hit handles it
        Entity t = findTarget(mc);
        if (t != null) strike(mc, t);
    }

    private static Entity findTarget(Minecraft mc) {
        var p = mc.player;
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getViewVector(1f).scale(range));
        Entity best = null;
        double bestD = Double.MAX_VALUE;
        List<Entity> cands = new ArrayList<>();
        if (playersOnly) cands.addAll(mc.level.players());
        else cands.addAll(mc.level.getEntities((Entity) null, p.getBoundingBox().inflate(range), e -> e instanceof LivingEntity));
        for (Entity e : cands) {
            if (e == p || !e.isAlive() || e.isSpectator() || Friends.isFriend(e)) continue;
            Optional<Vec3> hit = e.getBoundingBox().inflate(0.4).clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = eye.distanceToSqr(hit.get());
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }

    private static void strike(Minecraft mc, Entity t) {
        var p = mc.player;
        var conn = mc.getConnection();
        Vec3 from = p.position();
        Vec3 to = t.position();
        Vec3 line = to.subtract(from);
        double dist = line.length();
        if (dist < 4.2) { mc.gameMode.attack(p, t); p.swing(InteractionHand.MAIN_HAND); return; }
        Vec3 dir = line.scale(1.0 / dist);
        double trip = dist - STAND_OFF;

        // cut the trip into hops: hop i may be about 0.95 * sqrt(100 * i) blocks long
        List<Vec3> stops = new ArrayList<>();
        double done = 0;
        for (int i = 1; done < trip - 1e-6; i++) {
            done = Math.min(trip, done + 0.95 * Math.sqrt(100.0 * i));
            stops.add(from.add(dir.scale(done)));
            if (i > 60) { ImperialClient.notify(mc, "Reach: target too far"); return; }
        }
        for (Vec3 s : stops) {
            if (!mc.level.noCollision(p, p.getBoundingBox().move(s.x - from.x, s.y - from.y, s.z - from.z))) {
                ImperialClient.notify(mc, "Reach: path is blocked");
                return;
            }
        }

        for (Vec3 s : stops) conn.send(new ServerboundMovePlayerPacket.Pos(s.x, s.y, s.z, false, false));
        mc.gameMode.attack(p, t);
        p.swing(InteractionHand.MAIN_HAND);
        for (int i = stops.size() - 2; i >= 0; i--) {
            Vec3 s = stops.get(i);
            conn.send(new ServerboundMovePlayerPacket.Pos(s.x, s.y, s.z, false, false));
        }
        conn.send(new ServerboundMovePlayerPacket.Pos(from.x, from.y, from.z, p.onGround(), p.horizontalCollision));
    }
}
