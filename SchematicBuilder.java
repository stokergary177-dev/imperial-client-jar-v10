package com.imperial.client.modules;

import com.imperial.client.ImperialClient;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * Schematic builder (Baritone-style #build, in one module).
 *
 *   /builder list                 schematics found in config/imperial_schematics/, the Litematica "schematics" folder
 *                                 and WorldEdit's schematics folder (.schem .nbt .litematic; subfolders too). /builder folder shows them.
 *   /builder materials            what the loaded build is made of.   /builder ignore <block> | unignore | ignored
 *                                 skip blocks you do not want built (bedrock is skipped by default)
 *   /builder load <name>          load one (name with or without extension)
 *   /builder origin here|<x y z>  where the schematic's corner (0,0,0) goes. Default: where you stand when you start.
 *   then switch the module on (or /builder start). /builder stop to stop.
 *
 * What it does, all by itself:
 *  - Works one layer at a time, bottom up, placing every block it can reach, walking to the rest.
 *  - If something is in the way inside the build (terrain, wrong blocks), it mines it ("auto-mine").
 *  - If you run out of a block it opens the shop and buys it ("auto-shop"), then goes back to building.
 *      GUI mode (default): sends /shop, finds the block (paging and opening category buttons if needed),
 *        clicks it, and clicks any confirm/amount button that appears, until you have enough.
 *      Command mode:  /builder shopcmd buy {item} {amount}   (your server's own buy command; {item} is the
 *        item id like "cobblestone"). /builder shopcmd gui   switches back to the GUI.
 *      If the shop GUI is laid out in a way it does not understand it tells you what it saw in chat, and
 *        /builder shopdump prints every button name of the open menu so the layout can be tuned.
 *  - Blockstates: it matches the right block, and does its best on axis (logs/pillars), top/bottom slabs, stairs
 *    and doors facing, and chest/furnace-style facing. Anything fancier may come out in the wrong orientation.
 *
 * Honest limits: movement is "walk toward it and jump over obstacles", not a full pathfinder; it cannot scaffold up
 * to blocks higher than it can stand next to, and there is no rotating/mirroring the schematic.
 */
public final class SchematicBuilder extends Module {
    public static boolean autoMine = true, autoShop = true, airPlace = true;
    public static int perTick = 2;       // blocks placed per tick
    public static int builderSlot = 8;   // hotbar slot (0-8) that gets the block it is placing
    public static int shopClicks = 40;   // max shop clicks per restock trip
    public static String shopTemplate = ""; // blank = /shop GUI; otherwise a command with {item} and {amount}
    public static String shopCommand = "shop";

    /** Block ids that are never built (cannot be placed in survival, or you do not want them). Edit with /builder ignore. */
    private static final Set<String> IGNORED = new TreeSet<>(List.of("minecraft:bedrock", "minecraft:barrier", "minecraft:structure_void", "minecraft:light"));

    private static String blockId(String state) {
        int br = state.indexOf('[');
        String id = br < 0 ? state : state.substring(0, br);
        return id.contains(":") ? id : "minecraft:" + id;
    }

    private static boolean isIgnored(String state) { return IGNORED.contains(blockId(state)); }

    private static final double REACH = 4.4;
    private static SchematicBuilder instance;
    private static Schematic schem;
    private static BlockPos origin;

    private record Plan(BlockPos pos, Block block, BlockState desired, Item item, Map<String, String> props) {}
    private enum Mode { BUILD, SHOP }
    private enum Placed { OK, NO_ITEM, NO_SUPPORT, OBSTRUCTED }

    private final List<Plan> plans = new ArrayList<>();
    private final List<Plan> pending = new ArrayList<>();
    private final Map<Item, Integer> need = new LinkedHashMap<>();
    private final Map<Long, Integer> skipUntil = new HashMap<>();
    private final Set<Item> unavailable = new HashSet<>();
    private Mode mode = Mode.BUILD;
    private int ticks, lastProgress, lastPending, previousSlot = -1, awayTicks, doneCount, unavailableSince;
    private Vec3 lastPos = Vec3.ZERO;
    private Item missing;

    // shop state
    private Item shopItem;
    private int shopWant, shopStart, shopStage, shopTimer, shopClicksUsed, shopPages, shopCat, shopLastHave;
    private List<Integer> catSlots = new ArrayList<>();
    private String shopNote = "";
    private boolean inCat;

    public SchematicBuilder() { super("schematic_builder", "SchematicBuilder", Category.WORLD); instance = this; }
    @Override public boolean persist() { return false; }

    // ------------------------------------------------------------------ files / commands

    private static Path dir() {
        Path d = FabricLoader.getInstance().getConfigDir().resolve("imperial_schematics");
        try { Files.createDirectories(d); } catch (IOException ignored) {}
        return d;
    }

    /** Every place schematics are looked for: our own folder, Litematica's folder, WorldEdit's folder. */
    private static List<Path> dirs() {
        Path game = FabricLoader.getInstance().getGameDir();
        return List.of(dir(), game.resolve("schematics"), game.resolve("config").resolve("worldedit").resolve("schematics"));
    }

    private static boolean isSchem(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return Files.isRegularFile(p) && (n.endsWith(".schem") || n.endsWith(".litematic") || n.endsWith(".nbt"));
    }

    private static List<Path> allSchematics() {
        List<Path> out = new ArrayList<>();
        for (Path d : dirs()) {
            if (!Files.isDirectory(d)) continue;
            try (Stream<Path> s = Files.walk(d, 4)) { s.filter(SchematicBuilder::isSchem).forEach(out::add); } catch (IOException ignored) {}
        }
        return out;
    }

    private static String stripExt(String n) { int i = n.lastIndexOf('.'); return i < 0 ? n : n.substring(0, i); }

    /** Finds a schematic by file name, with or without extension, ignoring case and subfolders. */
    private static Path find(String name) {
        String want = name.trim().toLowerCase(Locale.ROOT);
        Path partial = null;
        for (Path p : allSchematics()) {
            String fn = p.getFileName().toString().toLowerCase(Locale.ROOT);
            if (fn.equals(want) || stripExt(fn).equals(want)) return p;
            if (partial == null && fn.contains(want)) partial = p;
        }
        return partial;
    }

    private static Path settingsFile() { return FabricLoader.getInstance().getConfigDir().resolve("imperial_builder.txt"); }

    private static void saveShop() {
        try { Files.writeString(settingsFile(), shopTemplate + "\n" + shopCommand + "\n" + String.join(",", IGNORED) + "\n"); } catch (IOException ignored) {}
    }

    private static void loadShop() {
        try {
            List<String> l = Files.readAllLines(settingsFile());
            if (l.size() > 0) shopTemplate = l.get(0).trim();
            if (l.size() > 1 && !l.get(1).isBlank()) shopCommand = l.get(1).trim();
            if (l.size() > 2) { IGNORED.clear(); for (String b : l.get(2).split(",")) if (!b.isBlank()) IGNORED.add(b.trim()); }
        } catch (IOException ignored) {}
    }

    private static int say(FabricClientCommandSource src, String m) { src.sendFeedback(Component.literal("[IMPERIAL] " + m)); return 1; }

    public static void register() {
        loadShop();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
                ClientCommandManager.literal("builder")
                        .then(ClientCommandManager.literal("list").executes(ctx -> {
                            List<String> names = allSchematics().stream().map(p -> p.getFileName().toString()).sorted().toList();
                            if (names.isEmpty()) return say(ctx.getSource(), "no schematics found. Put .schem / .nbt / .litematic files in " + dir() + "  (also checked: " + dirs().get(1) + " and " + dirs().get(2) + ")");
                            return say(ctx.getSource(), names.size() + " schematics: " + String.join(", ", names));
                        }))
                        .then(ClientCommandManager.literal("folder").executes(ctx -> say(ctx.getSource(), "schematic folders: " + dirs())))
                        .then(ClientCommandManager.literal("load").then(ClientCommandManager.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                            String name = StringArgumentType.getString(ctx, "name").trim();
                            Path f = find(name);
                            if (f == null) return say(ctx.getSource(), "no schematic called '" + name + "' (try /builder list, or /builder folder to see where I look)");
                            try {
                                schem = Schematic.load(f);
                                long skipped = schem.blocks.stream().filter(e -> isIgnored(e.state())).count();
                                return say(ctx.getSource(), "loaded " + schem.name + ": " + schem.blocks.size() + " blocks, "
                                        + schem.width + "x" + schem.height + "x" + schem.length + " (w x h x l)"
                                        + (skipped > 0 ? ", " + skipped + " of them are on the ignore list (/builder ignored)" : "")
                                        + ". /builder materials shows what it is made of.");
                            } catch (Exception e) { return say(ctx.getSource(), "could not load: " + e.getMessage()); }
                        })))
                        .then(ClientCommandManager.literal("origin")
                                .then(ClientCommandManager.literal("here").executes(ctx -> {
                                    Minecraft mc = Minecraft.getInstance();
                                    origin = mc.player.blockPosition();
                                    return say(ctx.getSource(), "origin = " + origin.toShortString());
                                }))
                                .then(ClientCommandManager.argument("x", IntegerArgumentType.integer())
                                        .then(ClientCommandManager.argument("y", IntegerArgumentType.integer())
                                                .then(ClientCommandManager.argument("z", IntegerArgumentType.integer()).executes(ctx -> {
                                                    origin = new BlockPos(IntegerArgumentType.getInteger(ctx, "x"), IntegerArgumentType.getInteger(ctx, "y"), IntegerArgumentType.getInteger(ctx, "z"));
                                                    return say(ctx.getSource(), "origin = " + origin.toShortString());
                                                })))))
                        .then(ClientCommandManager.literal("ignore").then(ClientCommandManager.argument("block", StringArgumentType.word()).executes(ctx -> {
                            String id = blockId(StringArgumentType.getString(ctx, "block").toLowerCase(Locale.ROOT));
                            IGNORED.add(id); saveShop();
                            return say(ctx.getSource(), id + " will be skipped (restart the build to apply)");
                        })))
                        .then(ClientCommandManager.literal("unignore").then(ClientCommandManager.argument("block", StringArgumentType.word()).executes(ctx -> {
                            String id = blockId(StringArgumentType.getString(ctx, "block").toLowerCase(Locale.ROOT));
                            boolean had = IGNORED.remove(id); saveShop();
                            return say(ctx.getSource(), had ? id + " will be built again" : id + " was not on the ignore list");
                        })))
                        .then(ClientCommandManager.literal("ignored").executes(ctx -> say(ctx.getSource(), "ignored blocks: " + String.join(", ", IGNORED))))
                        .then(ClientCommandManager.literal("materials").executes(ctx -> {
                            if (schem == null) return say(ctx.getSource(), "load a schematic first");
                            Map<String, Integer> c = new TreeMap<>();
                            for (Schematic.Entry e : schem.blocks) {
                                if (isIgnored(e.state())) continue;
                                String id = blockId(e.state());
                                c.merge(id.startsWith("minecraft:") ? id.substring(10) : id, 1, Integer::sum);
                            }
                            StringBuilder sb = new StringBuilder("materials (most first): ");
                            c.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(25)
                                    .forEach(e -> sb.append(e.getValue()).append("x ").append(e.getKey()).append(", "));
                            return say(ctx.getSource(), sb + (c.size() > 25 ? "... (" + c.size() + " kinds)" : ""));
                        }))
                        .then(ClientCommandManager.literal("start").executes(ctx -> { if (instance != null && !instance.isEnabled()) instance.setEnabled(true); return 1; }))
                        .then(ClientCommandManager.literal("stop").executes(ctx -> { if (instance != null && instance.isEnabled()) instance.setEnabled(false); return 1; }))
                        .then(ClientCommandManager.literal("status").executes(ctx -> say(ctx.getSource(), instance == null ? "not ready" : instance.statusLine())))
                        .then(ClientCommandManager.literal("clear").executes(ctx -> { schem = null; return say(ctx.getSource(), "schematic unloaded"); }))
                        .then(ClientCommandManager.literal("shopcmd").then(ClientCommandManager.argument("template", StringArgumentType.greedyString()).executes(ctx -> {
                            String t = StringArgumentType.getString(ctx, "template").trim();
                            if (t.startsWith("/")) t = t.substring(1);
                            if (t.equalsIgnoreCase("gui")) { shopTemplate = ""; saveShop(); return say(ctx.getSource(), "shop mode: GUI (/" + shopCommand + ")"); }
                            shopTemplate = t;
                            saveShop();
                            return say(ctx.getSource(), "shop mode: command '/" + t + "'  ({item} and {amount} get filled in)");
                        })))
                        .then(ClientCommandManager.literal("shopname").then(ClientCommandManager.argument("cmd", StringArgumentType.word()).executes(ctx -> {
                            shopCommand = StringArgumentType.getString(ctx, "cmd");
                            saveShop();
                            return say(ctx.getSource(), "the GUI shop is now opened with /" + shopCommand);
                        })))
                        .then(ClientCommandManager.literal("shopdump").executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            if (!(mc.screen instanceof AbstractContainerScreen<?> acs)) return say(ctx.getSource(), "open the shop menu first, then run this");
                            dump(mc, acs, true);
                            return 1;
                        }))));
    }

    private static void dump(Minecraft mc, AbstractContainerScreen<?> acs, boolean toChat) {
        var menu = acs.getMenu();
        StringBuilder sb = new StringBuilder("menu '" + acs.getTitle().getString() + "': ");
        int n = 0;
        for (var s : menu.slots) {
            if (s.container == mc.player.getInventory() || s.getItem().isEmpty()) continue;
            if (n++ >= 24) { sb.append("..."); break; }
            sb.append('[').append(s.index).append(' ').append(s.getItem().getHoverName().getString()).append("] ");
        }
        mc.player.displayClientMessage(Component.literal("§5[IMPERIAL] §f" + sb), false);
    }

    private String statusLine() {
        if (schem == null) return "no schematic loaded (/builder load <name>)";
        return schem.name + ": " + doneCount + "/" + plans.size() + " placed, " + mode + (isEnabled() ? "" : " (off)")
                + (origin != null ? ", origin " + origin.toShortString() : "");
    }

    // ------------------------------------------------------------------ setup

    private static BlockState parseState(String s, Map<String, String> propsOut) {
        int br = s.indexOf('[');
        String name = br < 0 ? s : s.substring(0, br);
        Identifier id = Identifier.tryParse(name);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return null;
        Block b = BuiltInRegistries.BLOCK.getValue(id);
        BlockState st = b.defaultBlockState();
        if (br >= 0 && s.endsWith("]")) {
            for (String kv : s.substring(br + 1, s.length() - 1).split(",")) {
                int eq = kv.indexOf('=');
                if (eq < 0) continue;
                String k = kv.substring(0, eq), v = kv.substring(eq + 1);
                propsOut.put(k, v);
                Property<?> prop = b.getStateDefinition().getProperty(k);
                if (prop != null) st = with(st, prop, v);
            }
        }
        return st;
    }

    private static <T extends Comparable<T>> BlockState with(BlockState s, Property<T> p, String v) {
        return p.getValue(v).map(x -> s.setValue(p, x)).orElse(s);
    }

    @Override protected void onEnable(Minecraft mc) {
        if (schem == null) { ImperialClient.notify(mc, "Builder: no schematic. /builder list, then /builder load <name>"); setEnabled(false); return; }
        if (mc.player == null) { setEnabled(false); return; }
        if (origin == null) origin = mc.player.blockPosition();
        plans.clear();
        int unknown = 0;
        for (Schematic.Entry e : schem.blocks) {
            if (isIgnored(e.state())) continue;
            Map<String, String> props = new HashMap<>();
            BlockState st = parseState(e.state(), props);
            if (st == null) { unknown++; continue; }
            Item item = st.getBlock().asItem();
            if (item == Items.AIR) continue; // fluids, fire, etc: nothing to place
            plans.add(new Plan(origin.offset(e.x(), e.y(), e.z()), st.getBlock(), st, item, props));
        }
        pending.clear(); need.clear(); skipUntil.clear(); unavailable.clear();
        mode = Mode.BUILD; ticks = 0; lastProgress = 0; lastPending = Integer.MAX_VALUE; awayTicks = 0; doneCount = 0;
        lastPos = mc.player.position();
        ImperialClient.notify(mc, "Builder: " + plans.size() + " blocks" + (unknown > 0 ? " (" + unknown + " unknown blocks skipped)" : "") + " at " + origin.toShortString());
    }

    @Override protected void onDisable(Minecraft mc) {
        if (mc == null) return;
        stopMoving(mc);
        if (mc.screen instanceof AbstractContainerScreen<?> && mode == Mode.SHOP && mc.player != null) mc.player.closeContainer();
        if (mc.player != null && previousSlot != -1) mc.player.getInventory().setSelectedSlot(previousSlot);
        previousSlot = -1;
        mode = Mode.BUILD;
    }

    private void stopMoving(Minecraft mc) {
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
    }

    // ------------------------------------------------------------------ main loop

    @Override public void onTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || p.isDeadOrDying()) { stopMoving(mc); return; }
        ticks++;
        if (mode == Mode.SHOP) { shopTick(mc, p); return; }
        if (mc.screen != null) { stopMoving(mc); return; }

        if (ticks % 10 == 1) refresh(mc, p);
        if (pending.isEmpty() && ticks > 5) {
            stopMoving(mc);
            ImperialClient.notify(mc, "Builder: finished (" + doneCount + " blocks)");
            say(mc, "finished " + (schem != null ? schem.name : "build"));
            setEnabled(false);
            return;
        }

        if (awayTicks > 0) { awayTicks--; mc.options.keyUp.setDown(true); if (awayTicks == 0) stopMoving(mc); return; }

        // lowest layer that still has workable blocks
        int layer = Integer.MAX_VALUE;
        for (Plan c : pending) if (!skipped(c) && c.pos().getY() < layer) layer = c.pos().getY();
        if (layer == Integer.MAX_VALUE) { stopMoving(mc); idleCheck(mc); return; }

        Vec3 eye = p.getEyePosition();
        int placed = 0;
        Plan mineTarget = null, nearest = null;
        double nearestD = Double.MAX_VALUE;
        missing = null;
        for (Plan c : pending) {
            if (c.pos().getY() != layer || skipped(c)) continue;
            double d = eye.distanceToSqr(c.pos().getX() + .5, c.pos().getY() + .5, c.pos().getZ() + .5);
            if (d < nearestD) { nearestD = d; nearest = c; }
            if (d > REACH * REACH) continue;
            BlockState cur = mc.level.getBlockState(c.pos());
            if (cur.is(c.block())) continue;
            if (!cur.canBeReplaced()) {
                if (autoMine && minable(mc, c.pos())) { if (mineTarget == null) mineTarget = c; }
                else skip(c, 400);
                continue;
            }
            if (placed >= perTick) continue;
            Placed r = place(mc, p, c);
            if (r == Placed.OK) placed++;
            else if (r == Placed.NO_SUPPORT) skip(c, 60);
            else if (r == Placed.OBSTRUCTED) awayTicks = 6;
        }

        if (placed > 0) { stopMoving(mc); lastProgress = ticks; return; }
        if (mineTarget != null) { stopMoving(mc); mine(mc, p, mineTarget.pos()); lastProgress = ticks; return; }

        if (missing != null) {
            stopMoving(mc);
            if (autoShop && !unavailable.contains(missing)) startShop(mc, p, missing);
            else {
                if (ticks % 100 == 0) ImperialClient.notify(mc, "Builder: out of " + name(missing));
                skipItem(missing);
            }
            return;
        }

        if (nearest != null) walkTo(mc, p, nearest.pos());

        // stuck for 6 seconds without placing / mining / moving: give up on the closest block for a while
        if (p.position().distanceToSqr(lastPos) > 1.0) { lastPos = p.position(); lastProgress = ticks; }
        if (ticks - lastProgress > 120 && nearest != null) { skip(nearest, 600); lastProgress = ticks; lastPos = p.position(); }
    }

    private void idleCheck(Minecraft mc) {
        if (ticks - lastProgress > 600) {
            StringBuilder sb = new StringBuilder();
            for (var e : need.entrySet()) if (unavailable.contains(e.getKey())) sb.append(e.getValue()).append("x ").append(name(e.getKey())).append(' ');
            say(mc, "stopped: " + pending.size() + " blocks left that I cannot do" + (sb.length() > 0 ? ". Still need: " + sb : ""));
            setEnabled(false);
        }
    }

    private static void say(Minecraft mc, String m) {
        if (mc.player != null) mc.player.displayClientMessage(Component.literal("§5[IMPERIAL] §fBuilder: " + m), false);
    }

    private static String name(Item i) { return BuiltInRegistries.ITEM.getKey(i).getPath(); }

    private boolean skipped(Plan c) {
        Integer until = skipUntil.get(c.pos().asLong());
        return until != null && until > ticks;
    }

    private void skip(Plan c, int forTicks) { skipUntil.put(c.pos().asLong(), ticks + forTicks); }

    private void skipItem(Item item) { for (Plan c : pending) if (c.item() == item) skip(c, 300); }

    /** Re-reads the world: what is already built, what is left, and how many of each block that needs. */
    private void refresh(Minecraft mc, LocalPlayer p) {
        pending.clear();
        need.clear();
        int done = 0;
        for (Plan c : plans) {
            if (!mc.level.hasChunkAt(c.pos())) continue;
            if (mc.level.getBlockState(c.pos()).is(c.block())) { done++; continue; }
            pending.add(c);
            need.merge(c.item(), 1, Integer::sum);
        }
        doneCount = done;
        Vec3 pp = p.position();
        pending.sort(Comparator.<Plan>comparingInt(c -> c.pos().getY())
                .thenComparingDouble(c -> pp.distanceToSqr(c.pos().getX() + .5, c.pos().getY(), c.pos().getZ() + .5)));
        if (pending.size() < lastPending) lastProgress = ticks;
        lastPending = pending.size();
        if (ticks % 2400 == 1) unavailable.clear(); // try the shop again now and then
    }

    // ------------------------------------------------------------------ walking / mining / placing

    private void walkTo(Minecraft mc, LocalPlayer p, BlockPos t) {
        double dx = t.getX() + .5 - p.getX(), dz = t.getZ() + .5 - p.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        double dy = t.getY() - p.getY();
        if (horiz < 2.4 && dy > 3.0) { // above anything we can reach from the ground
            for (Plan c : pending) if (c.pos().equals(t)) { skip(c, 1200); break; }
            if (ticks % 100 == 0) ImperialClient.notify(mc, "Builder: part of the build is too high to reach from the ground");
            stopMoving(mc);
            return;
        }
        p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        mc.options.keyUp.setDown(horiz > 1.6 || p.getEyePosition().distanceTo(Vec3.atCenterOf(t)) > REACH - 0.5);
        mc.options.keyJump.setDown(p.horizontalCollision && p.onGround());
    }

    private static boolean minable(Minecraft mc, BlockPos pos) {
        BlockState s = mc.level.getBlockState(pos);
        return !s.isAir() && !s.is(Blocks.BEDROCK) && s.getDestroySpeed(mc.level, pos) >= 0;
    }

    private void mine(Minecraft mc, LocalPlayer p, BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        var inv = p.getInventory();
        int best = inv.getSelectedSlot();
        float bestSpeed = inv.getItem(best).getDestroySpeed(state);
        for (int i = 0; i < 9; i++) {
            float sp = inv.getItem(i).getDestroySpeed(state);
            if (sp > bestSpeed + 0.01f) { bestSpeed = sp; best = i; }
        }
        if (best != inv.getSelectedSlot()) {
            if (previousSlot == -1) previousSlot = inv.getSelectedSlot();
            inv.setSelectedSlot(best);
        }
        Direction face = Direction.getApproximateNearest(p.getX() - (pos.getX() + .5), p.getEyeY() - (pos.getY() + .5), p.getZ() - (pos.getZ() + .5));
        mc.gameMode.continueDestroyBlock(pos, face);
        p.swing(InteractionHand.MAIN_HAND);
    }

    private static int count(LocalPlayer p, Item item) {
        int n = 0;
        var inv = p.getInventory();
        for (int i = 0; i < 36; i++) if (inv.getItem(i).is(item)) n += inv.getItem(i).getCount();
        if (p.getOffhandItem().is(item)) n += p.getOffhandItem().getCount();
        return n;
    }

    /** Returns the hotbar slot holding the item, pulling it in from the inventory if needed, or -1. */
    private int ensureInHotbar(Minecraft mc, LocalPlayer p, Item item) {
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) if (inv.getItem(i).is(item)) return i;
        for (int i = 9; i < 36; i++) {
            if (!inv.getItem(i).is(item)) continue;
            int dest = Math.max(0, Math.min(8, builderSlot));
            mc.gameMode.handleInventoryMouseClick(p.inventoryMenu.containerId, i, dest, ClickType.SWAP, p);
            return dest;
        }
        return -1;
    }

    private BlockHitResult clickFor(Minecraft mc, Plan c) {
        String axis = c.props().get("axis");
        boolean wantTop = "top".equals(c.props().get("half")) || "top".equals(c.props().get("type"));
        BlockHitResult fallback = null;
        for (Direction d : Direction.values()) {
            BlockPos nb = c.pos().relative(d);
            BlockState st = mc.level.getBlockState(nb);
            if (st.isAir() || st.canBeReplaced() || !st.getFluidState().isEmpty()) continue;
            if (mc.level.getBlockEntity(nb) != null) continue; // would open instead of placing
            Direction face = d.getOpposite();
            Vec3 at = Vec3.atCenterOf(nb).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            if (face.getAxis().isHorizontal()) at = new Vec3(at.x, nb.getY() + (wantTop ? 0.9 : 0.1), at.z);
            BlockHitResult hit = new BlockHitResult(at, face, nb, false);
            if (axis != null && face.getAxis().getName().equals(axis)) return hit; // log / pillar axis is decided by the face clicked
            if (axis == null) return hit;
            if (fallback == null) fallback = hit;
        }
        if (fallback != null) return fallback;
        if (!airPlace) return null;
        // nothing to click against: claim a click on the block below, same trick AirPlace uses
        return new BlockHitResult(new Vec3(c.pos().getX() + 0.5, c.pos().getY(), c.pos().getZ() + 0.5), Direction.UP, c.pos().below(), false);
    }

    private Placed place(Minecraft mc, LocalPlayer p, Plan c) {
        if (!mc.level.isUnobstructed(c.desired(), c.pos(), CollisionContext.empty())) return Placed.OBSTRUCTED;
        int slot = ensureInHotbar(mc, p, c.item());
        if (slot < 0) { if (missing == null) missing = c.item(); return Placed.NO_ITEM; }
        BlockHitResult hit = clickFor(mc, c);
        if (hit == null) return Placed.NO_SUPPORT;
        var inv = p.getInventory();
        if (previousSlot == -1) previousSlot = inv.getSelectedSlot();
        inv.setSelectedSlot(slot);
        Runnable act = () -> { mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit); p.swing(InteractionHand.MAIN_HAND); };

        // facing: stairs and doors face the way you look, most other blocks (chests, furnaces ...) face you
        Direction want = null;
        String f = c.props().get("facing");
        if (f != null) {
            Direction fd = Direction.byName(f);
            if (fd != null && fd.getAxis().isHorizontal()) want = (c.block() instanceof StairBlock || c.block() instanceof DoorBlock) ? fd : fd.getOpposite();
        }
        if (want != null) {
            Vec3 eye = p.getEyePosition();
            Rotations.silently(mc, eye.x + want.getStepX() * 3, eye.y, eye.z + want.getStepZ() * 3, act);
        } else act.run();
        return Placed.OK;
    }

    // ------------------------------------------------------------------ auto-shop

    private void startShop(Minecraft mc, LocalPlayer p, Item item) {
        mode = Mode.SHOP;
        shopItem = item;
        int have = count(p, item);
        shopWant = Math.max(1, Math.min(576, need.getOrDefault(item, 64) - have));
        shopStart = have; shopLastHave = have;
        shopStage = 0; shopTimer = 0; shopClicksUsed = 0; shopPages = 0; shopCat = 0;
        catSlots.clear();
        shopNote = "";
        inCat = false;
        say(mc, "out of " + name(item) + ", buying " + shopWant);
    }

    private void endShop(Minecraft mc, LocalPlayer p, boolean ok, String why) {
        if (mc.screen instanceof AbstractContainerScreen<?>) p.closeContainer();
        if (!ok) {
            unavailable.add(shopItem);
            say(mc, "could not buy " + name(shopItem) + " (" + why + ")");
            if (mc.screen instanceof AbstractContainerScreen<?> acs) dump(mc, acs, true);
            else if (!shopNote.isEmpty()) say(mc, shopNote);
        } else say(mc, "got " + name(shopItem) + ", back to building");
        mode = Mode.BUILD;
        lastProgress = ticks;
    }

    private static boolean isFiller(ItemStack s) {
        String n = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        return n.endsWith("glass_pane") || n.equals("barrier") || n.equals("air");
    }

    private static boolean nameHas(ItemStack s, String... words) {
        String n = s.getHoverName().getString().toLowerCase(Locale.ROOT);
        for (String w : words) if (n.contains(w)) return true;
        return false;
    }

    /** Buttons that must never be clicked: anything that sells, plus plain navigation we do not want to treat as a category. */
    private static boolean forbidden(ItemStack s) { return nameHas(s, "sell"); }

    private void click(Minecraft mc, LocalPlayer p, int slot) {
        mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId, slot, 0, ClickType.PICKUP, p);
        shopClicksUsed++;
        shopTimer = 0;
    }

    private void shopTick(Minecraft mc, LocalPlayer p) {
        shopTimer++;
        int have = count(p, shopItem);
        if (have - shopStart >= shopWant) { endShop(mc, p, true, ""); return; }
        if (shopClicksUsed > shopClicks) {
            if (have > shopStart) endShop(mc, p, true, "");           // partial restock is fine, it will come back for more
            else endShop(mc, p, false, "used " + shopClicks + " clicks");
            return;
        }
        if (p.getInventory().getFreeSlot() < 0 && have == shopLastHave && shopTimer > 20) { endShop(mc, p, have > shopStart, "inventory full"); return; }

        // ---------- command mode ----------
        if (!shopTemplate.isEmpty()) {
            if (shopStage == 0) {
                int amt = Math.min(64, shopWant - (have - shopStart));
                String cmd = shopTemplate.replace("{item}", name(shopItem)).replace("{amount}", String.valueOf(Math.max(1, amt)));
                mc.getConnection().sendCommand(cmd);
                shopClicksUsed++;
                shopStage = 1; shopTimer = 0; shopLastHave = have;
            } else if (shopTimer > 3 && have > shopLastHave) { shopStage = 0; }
            else if (shopTimer > 40) { shopNote = "the command '/" + shopTemplate + "' did not give any " + name(shopItem); endShop(mc, p, have > shopStart, "command bought nothing"); }
            return;
        }

        // ---------- GUI mode ----------
        // stages: 0 = waiting for the menu, 1 = looking around, 2 = just clicked the item (look for a confirm/amount button)
        if (!(mc.screen instanceof AbstractContainerScreen<?> acs)) {
            inCat = false;
            shopStage = 0;
            if (shopTimer == 1) mc.getConnection().sendCommand(shopCommand);
            else if (shopTimer > 60) { shopNote = "/" + shopCommand + " did not open a menu"; endShop(mc, p, have > shopStart, "shop did not open"); }
            return;
        }
        if (shopStage == 0) { shopStage = 1; shopTimer = 0; shopPages = 0; return; }
        if (shopTimer < 6) return; // let the menu contents arrive

        var menu = acs.getMenu();
        if (have > shopLastHave) { shopLastHave = have; }

        // 1) the block itself is on this page: click it
        for (var s : menu.slots) {
            if (s.container == p.getInventory() || s.getItem().isEmpty() || forbidden(s.getItem())) continue;
            if (s.getItem().is(shopItem)) { click(mc, p, s.index); shopStage = 2; return; }
        }
        // 2) just clicked an item and it is not on screen any more: a confirm / amount menu
        if (shopStage == 2) {
            Integer pick = null;
            for (var s : menu.slots) {
                if (s.container == p.getInventory() || s.getItem().isEmpty() || isFiller(s.getItem()) || forbidden(s.getItem())) continue;
                if (nameHas(s.getItem(), "confirm", "buy", "purchase", "accept")) { pick = s.index; break; }
            }
            if (pick == null) for (var s : menu.slots) {
                if (s.container == p.getInventory() || s.getItem().isEmpty() || isFiller(s.getItem()) || forbidden(s.getItem())) continue;
                if (nameHas(s.getItem(), "64", "stack", "max")) { pick = s.index; break; }
            }
            if (pick != null) { click(mc, p, pick); return; }
            shopStage = 1; // nothing recognisable here: carry on searching
        }
        // 3) next page of whatever menu we are in
        if (shopPages < 12) for (var s : menu.slots) {
            if (s.container == p.getInventory() || s.getItem().isEmpty() || forbidden(s.getItem())) continue;
            if (nameHas(s.getItem(), "next", "\u00bb", "forward")) { shopPages++; click(mc, p, s.index); return; }
        }
        // 4) not found here. At the main menu: work out the category buttons, then open them one at a time.
        if (!inCat && shopCat == 0) {
            for (var s : menu.slots) {
                if (s.container == p.getInventory() || s.getItem().isEmpty() || isFiller(s.getItem()) || forbidden(s.getItem())) continue;
                if (nameHas(s.getItem(), "close", "exit", "back", "balance", "info", "page", "previous", "next", "sell")) continue;
                catSlots.add(s.index);
            }
            shopCat = 1;
        }
        if (!inCat && !catSlots.isEmpty()) {
            int slot = catSlots.remove(0);
            shopPages = 0;
            inCat = true;
            click(mc, p, slot);
            return;
        }
        if (inCat && !catSlots.isEmpty()) { // that category did not have it: reopen /shop and try the next one
            p.closeContainer();
            inCat = false; shopStage = 0; shopTimer = 0; shopPages = 0;
            return;
        }
        shopNote = "looked through the shop but never saw " + name(shopItem);
        endShop(mc, p, have > shopStart, "not found in the shop");
    }

    // ------------------------------------------------------------------ hud

    @Override public void onHud(GuiGraphics g, Minecraft mc, float delta) {
        if (schem == null) return;
        String s = "Builder: " + doneCount + "/" + plans.size() + "  " + (mode == Mode.SHOP ? "shopping for " + (shopItem != null ? name(shopItem) : "?") : "building");
        g.drawString(mc.font, s, mc.getWindow().getGuiScaledWidth() / 2 - mc.font.width(s) / 2, 32, 0xFFFFD700, true);
    }
}
