package com.imperial.client;

import com.imperial.client.modules.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/** Every tweakable value, shown in the Settings screen and saved to the config. Add new ones at the bottom. */
public final class Settings {
    private Settings() {}

    public static boolean showModuleList = true;

    public static final class Setting {
        public final String key, label;
        public final double min, max, step;
        public final boolean toggle;
        public final String[] names; // optional: label for each whole number (for "mode" settings)
        public final DoubleSupplier get;
        public final DoubleConsumer set;

        Setting(String key, String label, double min, double max, double step, boolean toggle, String[] names, DoubleSupplier get, DoubleConsumer set) {
            this.key = key; this.label = label; this.min = min; this.max = max; this.step = step;
            this.toggle = toggle; this.names = names; this.get = get; this.set = set;
        }

        public String format() {
            double v = get.getAsDouble();
            if (toggle) return v > 0.5 ? "ON" : "OFF";
            if (names != null) return names[(int) Math.max(0, Math.min(names.length - 1, Math.round(v)))];
            if (step >= 1) return Integer.toString((int) Math.round(v));
            return String.format(Locale.ROOT, step >= 0.1 ? "%.1f" : "%.2f", v);
        }

        public void setClamped(double v) { set.accept(Math.max(min, Math.min(max, v))); }
    }

    public static final List<Setting> ALL = new ArrayList<>();

    private static void num(String key, String label, double min, double max, double step, DoubleSupplier g, DoubleConsumer s) {
        ALL.add(new Setting(key, label, min, max, step, false, null, g, s));
    }
    private static void mode(String key, String label, String[] names, DoubleSupplier g, DoubleConsumer s) {
        ALL.add(new Setting(key, label, 0, names.length - 1, 1, false, names, g, s));
    }
    private static void flag(String key, String label, DoubleSupplier g, DoubleConsumer s) {
        ALL.add(new Setting(key, label, 0, 1, 1, true, null, g, s));
    }

    static {
        // combat
        num("kill_aura.range", "KillAura range", 2.5, 6.0, 0.1, () -> SimpleModules.KillAura.range, v -> SimpleModules.KillAura.range = v);
        mode("kill_aura.priority", "KillAura target", new String[]{"Nearest", "Lowest health", "Most dangerous"},
                () -> SimpleModules.KillAura.priority, v -> SimpleModules.KillAura.priority = (int) Math.round(v));
        flag("kill_aura.players_only", "KillAura players only", () -> SimpleModules.KillAura.playersOnly ? 1 : 0, v -> SimpleModules.KillAura.playersOnly = v > 0.5);
        num("clip.confirm_up", "Clip up: clear blocks needed", 2, 18, 1, () -> (double) Clip.confirmUp, v -> Clip.confirmUp = (int) Math.round(v));
        num("clip.confirm_down", "Clip down: clear blocks needed", 2, 18, 1, () -> (double) Clip.confirmDown, v -> Clip.confirmDown = (int) Math.round(v));
        mode("combat_bot.style", "CombatBot style", new String[]{"Auto", "Sword", "Mace", "Crystal"},
                () -> CombatBot.style, v -> CombatBot.style = (int) Math.round(v));
        num("combat_bot.engage_range", "CombatBot engage range", 8, 30, 1, () -> CombatBot.engageRange, v -> CombatBot.engageRange = v);
        num("combat_bot.melee_range", "CombatBot melee range", 2.0, 4.0, 0.2, () -> CombatBot.meleeRange, v -> CombatBot.meleeRange = v);
        num("combat_bot.flee_health", "CombatBot flee below (hp)", 2, 16, 1, () -> CombatBot.fleeHealth, v -> CombatBot.fleeHealth = v);
        num("combat_bot.execute_health", "CombatBot execute below (hp)", 2, 16, 1, () -> CombatBot.executeHealth, v -> CombatBot.executeHealth = v);
        flag("combat_bot.auto_weapon", "CombatBot auto-weapon", () -> CombatBot.autoWeapon ? 1 : 0, v -> CombatBot.autoWeapon = v > 0.5);
        num("auto_dodge.range", "AutoDodge range", 2, 8, 0.5, () -> AutoDodge.range, v -> AutoDodge.range = v);
        num("auto_dodge.strength", "AutoDodge strength", 0.1, 0.8, 0.05, () -> AutoDodge.strength, v -> AutoDodge.strength = v);
        mode("combat_bot.priority", "CombatBot target", new String[]{"Nearest", "Lowest health", "Most dangerous"},
                () -> CombatBot.priority, v -> CombatBot.priority = (int) Math.round(v));
        num("air_place.target_range", "AirPlace target range", 3, 10, 0.5, () -> AirPlace.targetRange, v -> AirPlace.targetRange = v);
        flag("auto_crystal.auto_target", "AutoCrystal auto-target", () -> AutoCrystal.autoTarget ? 1 : 0, v -> AutoCrystal.autoTarget = v > 0.5);
        num("auto_crystal.target_range", "AutoCrystal target range", 3, 10, 0.5, () -> AutoCrystal.targetRange, v -> AutoCrystal.targetRange = v);
        num("mace_smash.height", "MaceSmash height", 4, 22, 1, () -> MaceSmash.maxHeight, v -> MaceSmash.maxHeight = (int) Math.round(v));
        num("lag_switch.seconds", "LagSwitch max hold (s)", 0.5, 4.0, 0.1, () -> LagSwitch.maxTicks / 20.0, v -> LagSwitch.maxTicks = (int) Math.round(v * 20));
        flag("lag_switch.hold_actions", "LagSwitch holds attacks", () -> LagSwitch.holdActions ? 1 : 0, v -> LagSwitch.holdActions = v > 0.5);
        num("hitboxes.expand", "Hitbox size", 0.0, 0.6, 0.05, () -> Hitboxes.expand, v -> Hitboxes.expand = v);
        num("auto_gapple.health", "AutoGapple below (hp)", 4, 19, 1, () -> CombatModules.AutoGapple.healthBelow, v -> CombatModules.AutoGapple.healthBelow = v);
        num("panic.health", "Panic logout at (hp)", 1, 10, 1, () -> CombatModules.Panic.logoutHealth, v -> CombatModules.Panic.logoutHealth = v);
        num("auto_crystal.delay", "AutoCrystal delay (ticks)", 0, 5, 1, () -> AutoCrystal.delay, v -> AutoCrystal.delay = (int) Math.round(v));
        num("auto_crystal.break_range", "AutoCrystal break range", 2.0, 6.0, 0.5, () -> AutoCrystal.breakRange, v -> AutoCrystal.breakRange = v);
        num("auto_crystal.place_range", "AutoCrystal place range", 2.0, 5.0, 0.5, () -> AutoCrystal.placeRange, v -> AutoCrystal.placeRange = v);
        flag("auto_crystal.near_players", "AutoCrystal only near players", () -> AutoCrystal.onlyNearPlayers ? 1 : 0, v -> AutoCrystal.onlyNearPlayers = v > 0.5);
        flag("auto_crystal.swap", "AutoCrystal auto-swap", () -> AutoCrystal.autoSwap ? 1 : 0, v -> AutoCrystal.autoSwap = v > 0.5);
        num("auto_spear.hold", "AutoSpear swap back after (ticks)", 2, 40, 1, () -> AutoSpear.holdTicks, v -> AutoSpear.holdTicks = (int) Math.round(v));
        flag("auto_spear.skip_mining", "AutoSpear skip when mining", () -> AutoSpear.skipWhenMining ? 1 : 0, v -> AutoSpear.skipWhenMining = v > 0.5);
        num("totem_break.range", "TotemBreak range", 2.0, 6.0, 0.5, () -> TotemBreak.range, v -> TotemBreak.range = v);
        num("totem_break.cooldown", "TotemBreak cooldown (ticks)", 1, 20, 1, () -> TotemBreak.cooldownTicks, v -> TotemBreak.cooldownTicks = (int) Math.round(v));
        num("nutcracker.range", "Nutcracker range", 2.0, 6.0, 0.5, () -> Nutcracker.range, v -> Nutcracker.range = v);
        num("nutcracker.cooldown", "Nutcracker cooldown (ticks)", 1, 20, 1, () -> Nutcracker.cooldownTicks, v -> Nutcracker.cooldownTicks = (int) Math.round(v));
        num("nutcracker.height", "Nutcracker fake-fall height", 4, 22, 1, () -> Nutcracker.fallHeight, v -> Nutcracker.fallHeight = (int) Math.round(v));
        flag("nutcracker.only_totem", "Nutcracker only vs totem holders", () -> Nutcracker.onlyTotem ? 1 : 0, v -> Nutcracker.onlyTotem = v > 0.5);
        flag("nutcracker.pop_follow", "Nutcracker pop follow-up smash", () -> Nutcracker.popFollowUp ? 1 : 0, v -> Nutcracker.popFollowUp = v > 0.5);
        num("elytra_mace.range", "ElytraMace engage range", 15, 100, 5, () -> ElytraMace.engageRange, v -> ElytraMace.engageRange = v);
        num("elytra_mace.climb", "ElytraMace climb above target", 10, 80, 5, () -> ElytraMace.climbHeight, v -> ElytraMace.climbHeight = (int) Math.round(v));
        num("elytra_mace.turn", "ElytraMace turn speed (deg/tick)", 4, 30, 1, () -> ElytraMace.turnRate, v -> ElytraMace.turnRate = v);
        flag("elytra_mace.boost", "ElytraMace use fireworks", () -> ElytraMace.boost ? 1 : 0, v -> ElytraMace.boost = v > 0.5);
        flag("elytra_mace.swap", "ElytraMace swap elytra off before hit", () -> ElytraMace.autoSwap ? 1 : 0, v -> ElytraMace.autoSwap = v > 0.5);
        num("elytra_mace.swap_dist", "ElytraMace swap distance", 4, 24, 1, () -> ElytraMace.swapDistance, v -> ElytraMace.swapDistance = (int) Math.round(v));
        num("spear_lunge.range", "SpearLunge range", 3, 16, 1, () -> SpearLunge.range, v -> SpearLunge.range = v);
        num("spear_lunge.cooldown", "SpearLunge jab cooldown (ticks)", 1, 20, 1, () -> SpearLunge.cooldownTicks, v -> SpearLunge.cooldownTicks = (int) Math.round(v));
        flag("spear_lunge.air_only", "SpearLunge only in the air", () -> SpearLunge.airOnly ? 1 : 0, v -> SpearLunge.airOnly = v > 0.5);
        flag("spear_lunge.charge", "SpearLunge hold right-click (lunge)", () -> SpearLunge.charge ? 1 : 0, v -> SpearLunge.charge = v > 0.5);
        flag("spear_lunge.jab", "SpearLunge jab (left-click)", () -> SpearLunge.jab ? 1 : 0, v -> SpearLunge.jab = v > 0.5);
        num("nuker.radius", "Nuker radius", 1, 6, 1, () -> Nuker.radius, v -> Nuker.radius = v);
        num("nuker.per_tick", "Nuker blocks per tick", 1, 20, 1, () -> Nuker.perTick, v -> Nuker.perTick = (int) Math.round(v));
        flag("nuker.flatten", "Nuker don't dig down", () -> Nuker.flatten ? 1 : 0, v -> Nuker.flatten = v > 0.5);
        num("aimbot.range", "Aimbot range", 3, 12, 1, () -> Aimbot.range, v -> Aimbot.range = v);
        num("aimbot.speed", "Aimbot speed (deg/tick)", 5, 90, 5, () -> Aimbot.speed, v -> Aimbot.speed = v);
        flag("aimbot.click", "Aimbot only while attacking", () -> Aimbot.needClick ? 1 : 0, v -> Aimbot.needClick = v > 0.5);
        flag("aimbot.head", "Aimbot aim at head", () -> Aimbot.head ? 1 : 0, v -> Aimbot.head = v > 0.5);
        num("magnet.range", "Magnet range", 3, 16, 1, () -> Magnet.range, v -> Magnet.range = v);
        flag("magnet.strafe", "Magnet strafe at close range", () -> Magnet.strafe ? 1 : 0, v -> Magnet.strafe = v > 0.5);
        flag("magnet.wtap", "Magnet W-tap", () -> Magnet.wtap ? 1 : 0, v -> Magnet.wtap = v > 0.5);
        num("skyfall.radius", "Skyfall radius", 3, 24, 1, () -> Skyfall.radius, v -> Skyfall.radius = v);
        num("skyfall.min_fall", "Skyfall min fall (blocks)", 1, 20, 1, () -> Skyfall.minFall, v -> Skyfall.minFall = v);
        num("pearl_escape.health", "PearlEscape at (hp)", 2, 20, 1, () -> PearlEscape.health, v -> PearlEscape.health = v);
        num("shield_breaker.range", "ShieldBreaker range", 3, 6, 1, () -> ShieldBreaker.range, v -> ShieldBreaker.range = v);
        num("pearl_catch.delay", "PearlCatch ticks before wind charge", 0, 6, 1, () -> PearlCatch.delay, v -> PearlCatch.delay = (int) Math.round(v));
        num("pearl_catch.pitch", "PearlCatch throw angle (90 = straight up)", 45, 90, 5, () -> PearlCatch.pitchUp, v -> PearlCatch.pitchUp = v);
        num("bow_aimbot.range", "BowAimbot range", 10, 120, 5, () -> BowAimbot.range, v -> BowAimbot.range = v);
        num("bow_aimbot.lead", "BowAimbot lead (0-1)", 0, 1, 0.25, () -> BowAimbot.lead, v -> BowAimbot.lead = v);
        flag("auto_clicker.always", "AutoClicker always on (no click needed)", () -> RejectsPack.AutoClicker.always ? 1 : 0, v -> RejectsPack.AutoClicker.always = v > 0.5);
        num("fast_ladder.speed", "FastLadder speed", 0.1, 1.0, 0.05, () -> RejectsPack.FastLadder.speed, v -> RejectsPack.FastLadder.speed = v);
        num("auto_pot.health", "AutoPot at (hp)", 2, 20, 1, () -> RejectsPack.AutoPot.health, v -> RejectsPack.AutoPot.health = v);
        num("player_logout.range", "PlayerLogout range", 10, 150, 10, () -> RejectsPack.PlayerLogout.range, v -> RejectsPack.PlayerLogout.range = v);
        num("jetpack.thrust", "Jetpack thrust", 0.02, 0.3, 0.02, () -> RejectsPack.Jetpack.thrust, v -> RejectsPack.Jetpack.thrust = v);
        num("boost.power", "Boost power", 0.5, 4, 0.1, () -> RejectsPack.Boost.power, v -> RejectsPack.Boost.power = v);
        num("vanish_alert.range", "VanishAlert range", 10, 120, 10, () -> VanishAlert.range, v -> VanishAlert.range = v);
        flag("vanish_alert.sound", "VanishAlert sound", () -> VanishAlert.sound ? 1 : 0, v -> VanishAlert.sound = v > 0.5);
        num("spear_mace_bot.difficulty", "SpearMaceBot difficulty (1 easy - 3 hard)", 1, 3, 1, () -> SpearMaceBot.difficulty, v -> SpearMaceBot.difficulty = (int) Math.round(v));
        num("spear_mace_bot.range", "SpearMaceBot range", 8, 60, 2, () -> SpearMaceBot.range, v -> SpearMaceBot.range = v);
        flag("spear_mace_bot.human", "SpearMaceBot natural-looking aim/timing", () -> SpearMaceBot.human ? 1 : 0, v -> SpearMaceBot.human = v > 0.5);
        num("spear_mace_bot.launch", "SpearMaceBot start launching at (blocks)", 4, 40, 2, () -> SpearMaceBot.launchDist, v -> SpearMaceBot.launchDist = v);
        num("wind_counter.range", "WindCounter range", 8, 40, 2, () -> WindCounter.range, v -> WindCounter.range = v);
        flag("elytra_mace.attack", "ElytraMace auto-attack", () -> ElytraMace.autoAttack ? 1 : 0, v -> ElytraMace.autoAttack = v > 0.5);
        num("builder.per_tick", "Builder blocks per tick", 1, 6, 1, () -> SchematicBuilder.perTick, v -> SchematicBuilder.perTick = (int) Math.round(v));
        num("builder.slot", "Builder hotbar slot (0-8)", 0, 8, 1, () -> SchematicBuilder.builderSlot, v -> SchematicBuilder.builderSlot = (int) Math.round(v));
        num("builder.shop_clicks", "Builder max shop clicks per trip", 10, 200, 5, () -> SchematicBuilder.shopClicks, v -> SchematicBuilder.shopClicks = (int) Math.round(v));
        flag("builder.auto_mine", "Builder auto-mine blocks in the way", () -> SchematicBuilder.autoMine ? 1 : 0, v -> SchematicBuilder.autoMine = v > 0.5);
        flag("builder.auto_shop", "Builder auto-buy missing blocks", () -> SchematicBuilder.autoShop ? 1 : 0, v -> SchematicBuilder.autoShop = v > 0.5);
        flag("builder.air_place", "Builder air place (no support)", () -> SchematicBuilder.airPlace ? 1 : 0, v -> SchematicBuilder.airPlace = v > 0.5);
        num("auto_web.range", "AutoWeb target range", 2, 6, 0.5, () -> AutoWeb.range, v -> AutoWeb.range = v);
        num("auto_trap.range", "AutoTrap target range", 3, 10, 0.5, () -> AutoTrap.range, v -> AutoTrap.range = v);
        num("auto_trap.per_tick", "AutoTrap blocks per tick", 1, 6, 1, () -> AutoTrap.perTick, v -> AutoTrap.perTick = (int) Math.round(v));
        flag("auto_trap.air_place", "AutoTrap air place", () -> AutoTrap.airPlace ? 1 : 0, v -> AutoTrap.airPlace = v > 0.5);
        num("reach.range", "Reach range", 6, 100, 2, () -> Reach.range, v -> Reach.range = v);
        flag("reach.players_only", "Reach players only", () -> Reach.playersOnly ? 1 : 0, v -> Reach.playersOnly = v > 0.5);
        num("auto_xp.per_tick", "AutoXP bottles per tick", 1, 8, 1, () -> AutoXP.perTick, v -> AutoXP.perTick = (int) Math.round(v));
        // movement
        num("speed.multiplier", "Speed", 1.0, 3.0, 0.1, () -> MoveModules.Speed.multiplier, v -> MoveModules.Speed.multiplier = v);
        num("step.height", "Step height", 1.0, 2.5, 0.5, () -> MoveModules.Step.height, v -> MoveModules.Step.height = v);
        num("high_jump.power", "HighJump power", 0.5, 1.5, 0.1, () -> MoveModules.HighJump.power, v -> MoveModules.HighJump.power = v);
        num("elytra_fly.speed", "ElytraFly speed", 0.5, 3.0, 0.1, () -> MoveModules.ElytraFly.speed, v -> MoveModules.ElytraFly.speed = v);
        num("no_clip.speed", "NoClip speed", 0.2, 1.2, 0.1, () -> NoClip.speed, v -> NoClip.speed = v);
        num("pos_beacon.interval", "PosBeacon interval (s)", 10, 120, 5, () -> TeamPos.PosBeacon.intervalTicks / 20.0, v -> TeamPos.PosBeacon.intervalTicks = (int) Math.round(v * 20));
        num("elytra_nav.speed", "ElytraNav speed", 0.5, 3.0, 0.1, () -> ElytraNav.speed, v -> ElytraNav.speed = v);
        num("elytra_nav.cruise", "ElytraNav cruise above target", 10, 80, 5, () -> ElytraNav.cruise, v -> ElytraNav.cruise = v);
        // world / render / player
        num("threat_radar.range", "ThreatRadar range", 32, 256, 16, () -> ThreatRadar.range, v -> ThreatRadar.range = v);
        num("new_chunks.threshold", "NewChunks sensitivity (ticks)", 200, 6000, 200, () -> (double) NewChunks.threshold, v -> NewChunks.threshold = (long) v);
        num("stash_score.min", "StashScore min boxes", 2, 30, 1, () -> StashScore.minContainers, v -> StashScore.minContainers = (int) Math.round(v));
        num("chest_stealer.delay", "ChestStealer delay (ticks)", 1, 10, 1, () -> UtilModules.ChestStealer.delay, v -> UtilModules.ChestStealer.delay = (int) Math.round(v));
        num("deep_finder.min_depth", "DeepFinder min depth", 2, 60, 2, () -> DeepFinder.minDepth, v -> DeepFinder.minDepth = v);
        num("netherite_finder.range", "NetheriteFinder draw range", 32, 256, 16, () -> NetheriteFinder.maxDistance, v -> NetheriteFinder.maxDistance = v);
        num("area_miner.max_volume", "AreaMiner max blocks", 1000, 200000, 1000, () -> AreaMiner.maxVolume, v -> AreaMiner.maxVolume = (int) Math.round(v));
        num("relog.tries", "Relog max tries", 1, 20, 1, () -> Relog.maxAttempts, v -> Relog.maxAttempts = (int) Math.round(v));
        num("relog.retry", "Relog retry delay (s)", 1, 10, 1, () -> Relog.retryTicks / 20.0, v -> Relog.retryTicks = (int) Math.round(v * 20));
        // general
        flag("friends.protect", "Protect friends", () -> Friends.protect ? 1 : 0, v -> Friends.protect = v > 0.5);
        flag("hud.module_list", "Show module list", () -> showModuleList ? 1 : 0, v -> showModuleList = v > 0.5);
    }

    static void load(Properties props) {
        for (Setting s : ALL) {
            String raw = props.getProperty("setting." + s.key);
            if (raw == null) continue;
            try { s.setClamped(Double.parseDouble(raw)); } catch (NumberFormatException ignored) {}
        }
    }

    static void save(Properties props) {
        for (Setting s : ALL) props.setProperty("setting." + s.key, Double.toString(s.get.getAsDouble()));
    }
}
