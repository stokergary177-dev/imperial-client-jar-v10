package com.imperial.client.modules;

import com.imperial.client.ImperialClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * One key press (default 7) = leave the server and rejoin it straight away.
 * It drops the connection, then reconnects to the same server as soon as the disconnect screen shows up. Servers
 * often refuse a very fast reconnect ("connection throttled"), so it keeps retrying every few seconds, up to
 * "max tries", and stops once you are back in.
 * Key 7 is also the vanilla hotbar slot 7. Rebind either one in Options > Controls if the overlap bothers you.
 */
public final class Relog extends Module {
    public static int maxAttempts = 6;
    public static int retryTicks = 60; // wait between tries (20 ticks = 1 second)

    private static ServerData pending;
    private static int attempts, cooldown;
    private static boolean sawDisconnect;

    public Relog() { super("relog", "Relog", Category.PLAYER, GLFW.GLFW_KEY_7); }
    @Override public boolean persist() { return false; }

    @Override protected void onEnable(Minecraft mc) {
        setEnabled(false); // one press = one relog
        ServerData sd = mc.getCurrentServer();
        if (sd == null || mc.getConnection() == null) { ImperialClient.notify(mc, "Relog: you are not on a multiplayer server"); return; }
        pending = sd;
        attempts = 0;
        cooldown = 0;
        sawDisconnect = false;
        mc.getConnection().getConnection().disconnect(Component.literal("[IMPERIAL] Relog"));
    }

    /** Runs every client tick, also while you are not in a world (the normal module tick does not). */
    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (pending == null) return;
            if (mc.level != null && mc.player != null) {
                if (sawDisconnect) pending = null; // we are back in
                return;
            }
            sawDisconnect = true;
            if (!(mc.screen instanceof DisconnectedScreen)) return; // still leaving, or a connection attempt is running
            if (cooldown > 0) { cooldown--; return; }
            if (attempts >= maxAttempts) { pending = null; return; }
            attempts++;
            cooldown = Math.max(1, retryTicks);
            ServerData sd = pending;
            ConnectScreen.startConnecting(mc.screen, mc, ServerAddress.parseString(sd.ip), sd, false, null);
        });
    }
}
