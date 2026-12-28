package com.imperial.client.modules;

import com.imperial.client.ImperialClient;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * Macro engine: write a small script, run it with one command. Macros are plain text files in
 * <minecraft>/config/imperial_macros/<name>.txt, one step per line ('#' starts a comment):
 *
 *   say <text>            send a chat message           /<command>  or  cmd <command>   run a command
 *   wait <ticks>          wait (20 ticks = 1 second)     waits <seconds>
 *   slot <1-9>            select a hotbar slot           use        right click once    attack   left click what you look at
 *   hold <key> <ticks>    hold forward|back|left|right|jump|sneak|sprint|attack|use for that long (the macro waits)
 *   look <yaw> <pitch>    face a direction               turn <dyaw> <dpitch>   rotate by that much
 *   module <id> on|off|toggle    switch any Imperial module (ids from /imperial list, e.g. nutcracker)
 *   repeat <n> ... end    loop the steps in between n times (repeat 0 = until you stop it)
 *   notify <text>         action-bar message             stop       end the macro
 *
 *   /macro list | run <name> | stop | new <name> <steps separated by ;> | show <name> | delete <name> | examples
 *
 * Example:  /macro new farm repeat 0; hold forward 40; attack; wait 10; end
 */
public final class Macros extends Module {
    private static Macros instance;
    private static final int MAX_STEPS_PER_TICK = 100;

    private List<String> steps = new ArrayList<>();
    private String running = "";
    private int pc, waitTicks;
    private final Deque<int[]> loops = new ArrayDeque<>();
    private final Map<KeyMapping, Integer> held = new HashMap<>();

    public Macros() { super("macros", "Macros", Category.PLAYER); instance = this; }
    @Override public boolean persist() { return false; }

    // ------------------------------------------------------------------ files / commands

    private static Path dir() {
        Path d = FabricLoader.getInstance().getConfigDir().resolve("imperial_macros");
        try { Files.createDirectories(d); } catch (IOException ignored) {}
        return d;
    }

    private static Path file(String name) { return dir().resolve(name.replaceAll("[^A-Za-z0-9_\\-]", "_") + ".txt"); }

    private static int say(FabricClientCommandSource src, String m) { src.sendFeedback(Component.literal("[IMPERIAL] " + m)); return 1; }

    private static void writeExamples(boolean force) {
        Map<String, String> ex = new LinkedHashMap<>();
        ex.put("autoclick", "# left click what you are looking at, about 5 times a second\nrepeat 0\nattack\nwait 4\nend\n");
        ex.put("afk_jump", "# hop every couple of seconds so you do not get kicked for AFK\nrepeat 0\nhold jump 2\nwaits 30\nend\n");
        ex.put("spin", "# slowly spin on the spot\nrepeat 0\nturn 6 0\nwait 1\nend\n");
        ex.put("farm_line", "# walk forward breaking what is in front of you\nrepeat 0\nhold forward 20\nattack\nwait 5\nend\n");
        ex.put("kit_cycle", "# cycle through the hotbar every 2 seconds\nrepeat 0\nslot 1\nwaits 2\nslot 2\nwaits 2\nslot 3\nwaits 2\nend\n");
        for (var e : ex.entrySet()) {
            Path f = file(e.getKey());
            if (force || !Files.exists(f)) try { Files.writeString(f, e.getValue()); } catch (IOException ignored) {}
        }
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommandManager.literal("macro")
                        .then(ClientCommandManager.literal("list").executes(ctx -> {
                            try (Stream<Path> s = Files.list(dir())) {
                                List<String> n = s.map(p -> p.getFileName().toString()).filter(x -> x.endsWith(".txt"))
                                        .map(x -> x.substring(0, x.length() - 4)).sorted().toList();
                                return say(ctx.getSource(), n.isEmpty() ? "no macros yet. /macro examples makes a few, /macro new <name> <steps> makes your own" : "macros: " + String.join(", ", n));
                            } catch (IOException e) { return say(ctx.getSource(), "could not read " + dir()); }
                        }))
                        .then(ClientCommandManager.literal("examples").executes(ctx -> { writeExamples(true); return say(ctx.getSource(), "wrote example macros, see /macro list"); }))
                        .then(ClientCommandManager.literal("run").then(ClientCommandManager.argument("name", StringArgumentType.word())
                                .suggests((c, b) -> { try (Stream<Path> s = Files.list(dir())) { s.map(p -> p.getFileName().toString()).filter(x -> x.endsWith(".txt")).forEach(x -> b.suggest(x.substring(0, x.length() - 4))); } catch (IOException ignored) {} return b.buildFuture(); })
                                .executes(ctx -> { String err = instance == null ? "not ready" : instance.start(StringArgumentType.getString(ctx, "name")); return say(ctx.getSource(), err == null ? "running " + StringArgumentType.getString(ctx, "name") : err); })))
                        .then(ClientCommandManager.literal("stop").executes(ctx -> { if (instance != null) instance.setEnabled(false); return say(ctx.getSource(), "macro stopped"); }))
                        .then(ClientCommandManager.literal("new").then(ClientCommandManager.argument("name", StringArgumentType.word())
                                .then(ClientCommandManager.argument("steps", StringArgumentType.greedyString()).executes(ctx -> {
                                    String name = StringArgumentType.getString(ctx, "name");
                                    String body = String.join("\n", Arrays.stream(StringArgumentType.getString(ctx, "steps").split(";")).map(String::trim).filter(x -> !x.isEmpty()).toList()) + "\n";
                                    try { Files.writeString(file(name), body); } catch (IOException e) { return say(ctx.getSource(), "could not save: " + e.getMessage()); }
                                    return say(ctx.getSource(), "saved macro '" + name + "' - run it with /macro run " + name);
                                }))))
                        .then(ClientCommandManager.literal("show").then(ClientCommandManager.argument("name", StringArgumentType.word()).executes(ctx -> {
                            try { return say(ctx.getSource(), "\n" + Files.readString(file(StringArgumentType.getString(ctx, "name")))); }
                            catch (IOException e) { return say(ctx.getSource(), "no such macro"); }
                        })))
                        .then(ClientCommandManager.literal("delete").then(ClientCommandManager.argument("name", StringArgumentType.word()).executes(ctx -> {
                            try { return say(ctx.getSource(), Files.deleteIfExists(file(StringArgumentType.getString(ctx, "name"))) ? "deleted" : "no such macro"); }
                            catch (IOException e) { return say(ctx.getSource(), "could not delete: " + e.getMessage()); }
                        })))));
        writeExamples(false);
    }

    // ------------------------------------------------------------------ run

    /** Returns an error message, or null when it started. */
    private String start(String name) {
        List<String> lines;
        try { lines = Files.readAllLines(file(name)); } catch (IOException e) { return "no macro called '" + name + "' (see /macro list)"; }
        steps = new ArrayList<>();
        for (String l : lines) { String t = l.trim(); if (!t.isEmpty() && !t.startsWith("#")) steps.add(t); }
        if (steps.isEmpty()) return "macro '" + name + "' is empty";
        running = name;
        if (isEnabled()) { onEnable(Minecraft.getInstance()); } else setEnabled(true);
        return null;
    }

    @Override protected void onEnable(Minecraft mc) {
        if (steps.isEmpty()) { ImperialClient.notify(mc, "Macros: nothing loaded. /macro run <name>"); setEnabled(false); return; }
        pc = 0; waitTicks = 0; loops.clear(); releaseAll(mc);
    }

    @Override protected void onDisable(Minecraft mc) { if (mc != null) releaseAll(mc); loops.clear(); }

    private void releaseAll(Minecraft mc) {
        for (KeyMapping k : held.keySet()) k.setDown(false);
        held.clear();
    }

    private static KeyMapping key(Minecraft mc, String n) {
        return switch (n.toLowerCase(Locale.ROOT)) {
            case "forward", "w" -> mc.options.keyUp;
            case "back", "backward", "s" -> mc.options.keyDown;
            case "left", "a" -> mc.options.keyLeft;
            case "right", "d" -> mc.options.keyRight;
            case "jump", "space" -> mc.options.keyJump;
            case "sneak", "shift" -> mc.options.keyShift;
            case "sprint" -> mc.options.keySprint;
            case "attack" -> mc.options.keyAttack;
            case "use" -> mc.options.keyUse;
            default -> null;
        };
    }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null) return;
        // release held keys whose time is up
        for (var it = held.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getValue() <= 1) { e.getKey().setDown(false); it.remove(); } else e.setValue(e.getValue() - 1);
        }
        if (waitTicks > 0) { waitTicks--; return; }

        int guard = 0;
        while (pc < steps.size() && waitTicks == 0 && guard++ < MAX_STEPS_PER_TICK) {
            String line = steps.get(pc++);
            if (!exec(mc, p, line)) { setEnabled(false); return; }
        }
        if (pc >= steps.size() && waitTicks == 0 && held.isEmpty()) { ImperialClient.notify(mc, "Macro '" + running + "' finished"); setEnabled(false); }
    }

    private static int num(String s, int def) { try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return def; } }
    private static float flt(String s, float def) { try { return Float.parseFloat(s.trim()); } catch (NumberFormatException e) { return def; } }

    /** Runs one step. Returns false to end the macro. */
    private boolean exec(Minecraft mc, net.minecraft.client.player.LocalPlayer p, String line) {
        String cmd, arg;
        int sp = line.indexOf(' ');
        if (line.startsWith("/")) { cmd = "cmd"; arg = line.substring(1); }
        else { cmd = (sp < 0 ? line : line.substring(0, sp)).toLowerCase(Locale.ROOT); arg = sp < 0 ? "" : line.substring(sp + 1).trim(); }
        switch (cmd) {
            case "say" -> mc.getConnection().sendChat(arg);
            case "cmd" -> mc.getConnection().sendCommand(arg.startsWith("/") ? arg.substring(1) : arg);
            case "wait" -> waitTicks = Math.max(0, num(arg, 1));
            case "waits" -> waitTicks = Math.max(0, Math.round(flt(arg, 1) * 20));
            case "slot" -> p.getInventory().setSelectedSlot(Math.max(0, Math.min(8, num(arg, 1) - 1)));
            case "use" -> { mc.gameMode.useItem(p, InteractionHand.MAIN_HAND); p.swing(InteractionHand.MAIN_HAND); }
            case "attack" -> {
                if (mc.crosshairPickEntity != null) mc.gameMode.attack(p, mc.crosshairPickEntity);
                else if (mc.hitResult instanceof BlockHitResult bhr && mc.hitResult.getType() == HitResult.Type.BLOCK) mc.gameMode.startDestroyBlock(bhr.getBlockPos(), bhr.getDirection());
                p.swing(InteractionHand.MAIN_HAND);
            }
            case "hold" -> {
                String[] a = arg.split("\\s+");
                KeyMapping k = key(mc, a[0]);
                if (k == null) { ImperialClient.notify(mc, "Macro: unknown key '" + a[0] + "'"); return false; }
                int t = Math.max(1, a.length > 1 ? num(a[1], 1) : 1);
                k.setDown(true);
                held.put(k, t);
                waitTicks = t;
            }
            case "look" -> { String[] a = arg.split("\\s+"); p.setYRot(flt(a[0], p.getYRot())); if (a.length > 1) p.setXRot(flt(a[1], p.getXRot())); }
            case "turn" -> { String[] a = arg.split("\\s+"); p.setYRot(p.getYRot() + flt(a[0], 0)); if (a.length > 1) p.setXRot(Math.max(-90, Math.min(90, p.getXRot() + flt(a[1], 0)))); }
            case "module" -> {
                String[] a = arg.split("\\s+");
                for (Module m : ImperialClient.MODULES) if (m.id().equalsIgnoreCase(a[0]) && m != this) {
                    String how = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "toggle";
                    if (how.equals("on")) m.setEnabled(true); else if (how.equals("off")) m.setEnabled(false); else m.toggle();
                }
            }
            case "notify" -> ImperialClient.notify(mc, arg);
            case "repeat" -> { int n = num(arg, 1); loops.push(new int[]{pc, n <= 0 ? -1 : n}); }
            case "end" -> {
                int[] top = loops.peek();
                if (top == null) break;
                if (top[1] == -1) pc = top[0];
                else if (--top[1] > 0) pc = top[0];
                else loops.pop();
            }
            case "stop" -> { return false; }
            default -> { ImperialClient.notify(mc, "Macro: unknown step '" + line + "'"); return false; }
        }
        return true;
    }
}
