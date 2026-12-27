package com.mcseasons.command;

import com.mcseasons.config.SeasonsConfig;
import com.mcseasons.season.Season;
import com.mcseasons.season.SeasonClock;
import com.mcseasons.season.SeasonState;
import com.mcseasons.weather.WeatherController;
import com.mcseasons.world.AvalancheManager;
import com.mcseasons.world.SnowColumn;
import com.mcseasons.world.WorldSim;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;

import java.util.Arrays;
import java.util.Locale;

public final class SeasonsCommand {
    private SeasonsCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("seasons")
                .then(Commands.literal("info").executes(SeasonsCommand::info))
                .then(Commands.literal("set").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("season", StringArgument.word())
                                .suggests(net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> SuggestionContext.suggest(
                                        Arrays.stream(Season.values()).map(s -> s.name().toLowerCase(Locale.ROOT)), b)))
                                .executes(SeasonsCommand::setSeason)))
                .then(Commands.literal("storm").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("intensity", FloatArgument.floatArg(0, 1))
                                .executes(SeasonsCommand::storm)))
                .then(Commands.literal("clear").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(SeasonsCommand::clear))
                .then(Commands.literal("drystorm").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(SeasonsCommand::dryStorm))
                .then(Commands.literal("wind").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("degrees", FloatArgument.floatArg())
                                .then(Commands.argument("strength", FloatArgument.floatArg(0, 2))
                                        .executes(SeasonsCommand::wind))))
                .then(Commands.literal("water").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("balance", FloatArgument.floatArg(-1, 1))
                                .executes(SeasonsCommand::water)))
                .then(Commands.literal("avalanche").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("layers", IntegerArgument.integer(1, 200))
                                .executes(SeasonsCommand::avalanche)))
                .then(Commands.literal("simulate").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("columns", IntegerArgument.integer(1, 2_000_000))
                                .executes(SeasonsCommand::simulate)))
                .then(Commands.literal("temperature").executes(SeasonsCommand::temperature))
                .then(Commands.literal("heatmap").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(SeasonsCommand::heatmap))
                .then(Commands.literal("snowstats").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(SeasonsCommand::snowStats))
                .then(Commands.literal("profile").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(SeasonsCommand::profile))
                .then(Commands.literal("config").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .executes(SeasonsCommand::listConfig)
                        .then(Commands.argument("key", StringArgument.word())
                                .suggests(net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> SuggestionContext.suggest(SeasonsConfig.keys(), b)))
                                .executes(SeasonsCommand::getConfig)
                                .then(Commands.argument("value", StringArgument.word())
                                        .executes(SeasonsCommand::setConfig))))
        );
    }

    private static void say(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
    }

    private static int info(CommandContext<CommandSourceStack> c) {
        SeasonState st = SeasonState.get(c.getSource().getServer());
        double day = SeasonClock.seasonProgress() * SeasonClock.daysPerSeason;
        float windDeg = (float) Math.toDegrees(st.windAngle) % 360f;
        say(c, String.format(Locale.ROOT, "§6%s§r, day %.1f of %d  (temp offset %+.2f)",
                SeasonClock.season().displayName, day + 1, SeasonClock.daysPerSeason, SeasonClock.temperatureOffset()));
        double autumnLine = SeasonClock.autumnSnowLine(), springLine = SeasonClock.meltLine();
        if (autumnLine != Double.MAX_VALUE) say(c, String.format(Locale.ROOT, "Snowline coming down: snow above y=%.0f", autumnLine));
        if (springLine != Double.MAX_VALUE) say(c, String.format(Locale.ROOT, "Thaw climbing: snow melts below y=%.0f", springLine));
        say(c, String.format(Locale.ROOT, "Water balance %+.2f (rivers %+d), %.1f days since rain",
                st.waterBalance, WeatherController.riverTarget(), st.daysSinceRain));
        say(c, String.format(Locale.ROOT, "Wind %.2f toward %.0f°, storm %.2f%s, avalanches %d",
                st.windStrength, windDeg < 0 ? windDeg + 360 : windDeg, st.storm,
                st.dryStormTicks > 0 ? " (dry storm)" : "", AvalancheManager.activeCount()));
        say(c, "Flooded blocks " + st.flooded.size() + ", dried blocks " + st.dried.size());
        say(c, com.mcseasons.world.Runoff.stats(c.getSource().getLevel()));
        say(c, com.mcseasons.world.WoodRot.stats(c.getSource().getLevel()));
        if (SeasonsConfig.get().temperature) {
            net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(c.getSource().getPosition());
            say(c, "Air temperature " + com.mcseasons.world.Temperature.format(
                    com.mcseasons.world.Temperature.felt(c.getSource().getLevel(), at)) + "; " + com.mcseasons.world.Thermal.stats());
        }
        if (com.mcseasons.world.WaterSim.enabled()) {
            say(c, com.mcseasons.world.WaterSim.stats());
            net.minecraft.core.BlockPos here = net.minecraft.core.BlockPos.containing(c.getSource().getPosition());
            say(c, com.mcseasons.world.Groundwater.stats(c.getSource().getLevel(), here.getX(), here.getZ()));
        }
        return 1;
    }

    private static int temperature(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getLevel();
        net.minecraft.core.BlockPos here = net.minecraft.core.BlockPos.containing(c.getSource().getPosition());
        float amb = com.mcseasons.world.Temperature.ambient(level, here.above());
        float felt = com.mcseasons.world.Temperature.felt(level, here);
        say(c, String.format(Locale.ROOT, "Air here §6%s§r (outdoors in the shade %s)",
                com.mcseasons.world.Temperature.format(felt), com.mcseasons.world.Temperature.format(amb)));
        say(c, com.mcseasons.world.Thermal.describe(level, here.above()));
        if (com.mcseasons.world.Thermal.smoky(level, here.above())) say(c, "§7Thick smoke: it needs a chimney or an opening up high.");
        say(c, com.mcseasons.world.Thermal.stats());
        return 1;
    }

    private static int heatmap(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        boolean on = com.mcseasons.world.Heatmap.toggle(c.getSource().getPlayerOrException());
        say(c, on ? "Heat map on: temperatures of a slice through what you look at. Run again to turn it off."
                : "Heat map off.");
        return 1;
    }

    private static int setSeason(CommandContext<CommandSourceStack> c) {
        Season target;
        try {
            target = Season.valueOf(StringArgument.getString(c, "season").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            c.getSource().sendFailure(Component.literal("Unknown season"));
            return 0;
        }
        SeasonState st = SeasonState.get(c.getSource().getServer());
        long day = SeasonClock.dayTime / 24000L;
        int dps = SeasonClock.daysPerSeason;
        // Choose an offset so today is the first day of the target season.
        int wanted = target.ordinal() * dps;
        st.dayOffset = (int) Math.floorMod(wanted - day, 4L * dps);
        st.setDirty();
        SeasonClock.dayOffset = st.dayOffset;
        WeatherController.syncAll(c.getSource().getServer());
        say(c, "Season set to " + target.displayName);
        return 1;
    }

    private static int storm(CommandContext<CommandSourceStack> c) {
        float i = FloatArgument.getFloat(c, "intensity");
        ServerLevel level = c.getSource().getServer().overworld();
        SeasonState st = SeasonState.get(c.getSource().getServer());
        // Without thunder the sky settles at 0.4 x the peak: pick the peak that holds this intensity.
        st.stormPeak = i > 0.5f ? i : i / 0.4f;
        st.storm = i;
        st.weatherTimer = 12000;
        level.getServer().setWeatherParameters(0, 12000, true, i > 0.5f);
        say(c, "Storm started at intensity " + i);
        return 1;
    }

    private static int clear(CommandContext<CommandSourceStack> c) {
        SeasonState st = SeasonState.get(c.getSource().getServer());
        st.storm = 0;
        st.dryStormTicks = 0;
        st.weatherTimer = 12000;
        c.getSource().getServer().setWeatherParameters(12000, 0, false, false);
        say(c, "Weather cleared");
        return 1;
    }

    private static int dryStorm(CommandContext<CommandSourceStack> c) {
        SeasonState st = SeasonState.get(c.getSource().getServer());
        st.dryStormTicks = 6000;
        say(c, "Dry thunderstorm started (wind + lightning, no rain)");
        return 1;
    }

    private static int wind(CommandContext<CommandSourceStack> c) {
        SeasonState st = SeasonState.get(c.getSource().getServer());
        st.windAngle = (float) Math.toRadians(FloatArgument.getFloat(c, "degrees"));
        st.windStrength = FloatArgument.getFloat(c, "strength");
        st.windOverrideTicks = 6000;
        say(c, "Wind set for 5 minutes (0° = east, 90° = south)");
        return 1;
    }

    private static int water(CommandContext<CommandSourceStack> c) {
        SeasonState st = SeasonState.get(c.getSource().getServer());
        st.waterBalance = FloatArgument.getFloat(c, "balance");
        st.setDirty();
        say(c, "Water balance set to " + st.waterBalance);
        return 1;
    }

    private static int avalanche(CommandContext<CommandSourceStack> c) {
        // Works from a player or from /execute positioned ... rotated ... (consoles, command blocks).
        Direction dir = Direction.fromYRot(c.getSource().getRotation().y);
        int layers = IntegerArgument.getInteger(c, "layers");
        var pos = c.getSource().getPosition();
        int x = Mth.floor(pos.x) + dir.getStepX() * 2, z = Mth.floor(pos.z) + dir.getStepZ() * 2;
        if (!AvalancheManager.start(c.getSource().getLevel(), x, z, layers, dir)) {
            say(c, "No avalanche: they're turned off, or too many are already running");
            return 0;
        }
        say(c, "Avalanche released toward " + dir.getName() + ": the slab broke loose over " + AvalancheManager.lastReleased + " columns");
        return 1;
    }

    private static int simulate(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getServer().overworld();
        int columns = IntegerArgument.getInteger(c, "columns");
        int x = Mth.floor(c.getSource().getPosition().x), z = Mth.floor(c.getSource().getPosition().z);
        CommandSourceStack src = c.getSource();
        // Run over the next ticks (20 ms each) so a big fast-forward can't stall the server.
        WorldSim.queueSimulation(x, z, SeasonsConfig.get().simulationRadius, columns,
                msg -> src.sendSuccess(() -> Component.literal(msg), false));
        say(c, String.format(Locale.ROOT, "Simulating %d columns around %d %d over the next ticks...", columns, x, z));
        return 1;
    }

    /** Snow cover report around the source: depth spread and how many columns stick up like pillars. */
    /** Snow depth (layers) and surface height of the 40 columns downwind of the caller, nearest first: shows the shape of drifts. */
    private static int profile(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getServer().overworld();
        double x = c.getSource().getPosition().x, z = c.getSource().getPosition().z;
        float s = SeasonClock.windStrength();
        double dx = s > 0.01f ? SeasonClock.windX / s : 1, dz = s > 0.01f ? SeasonClock.windZ / s : 0;
        StringBuilder sb = new StringBuilder("Snow depth downwind (layers@surface y):");
        for (int i = 0; i < 40; i++) {
            int bx = Mth.floor(x + dx * i), bz = Mth.floor(z + dz * i);
            if (!level.hasChunk(bx >> 4, bz >> 4)) break;
            SnowColumn col = SnowColumn.of(level, bx, bz);
            sb.append(' ').append(col.depth()).append('@').append(col.surface() / 8);
        }
        say(c, sb.toString());
        return 1;
    }

    private static int snowStats(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getServer().overworld();
        int cx = Mth.floor(c.getSource().getPosition().x), cz = Mth.floor(c.getSource().getPosition().z);
        int r = SeasonsConfig.get().simulationRadius;
        int cols = 0, snowy = 0, maxDepth = 0, pillars = 0;
        long total = 0;
        String maxAt = "";
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                com.mcseasons.world.SnowColumn col = com.mcseasons.world.SnowColumn.of(level, x, z);
                cols++;
                if (col.depth() == 0) continue;
                snowy++;
                total += col.depth();
                if (col.depth() > maxDepth) { maxDepth = col.depth(); maxAt = x + " " + col.surfaceBlockY() + " " + z; }
                int highest = Integer.MIN_VALUE;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    highest = Math.max(highest, com.mcseasons.world.SnowColumn.of(level, x + d.getStepX(), z + d.getStepZ()).surface());
                }
                if (col.surface() - highest >= 16) pillars++;
            }
        }
        say(c, String.format(Locale.ROOT, "%d columns, %d snowy, avg depth %.1f layers, max %d at %s, %d snow spikes (2+ blocks above all neighbours)",
                cols, snowy, snowy == 0 ? 0 : (double) total / snowy, maxDepth, maxAt, pillars));
        return 1;
    }

    private static int listConfig(CommandContext<CommandSourceStack> c) {
        say(c, "Settings: " + String.join(", ", SeasonsConfig.keys()));
        return 1;
    }

    private static int getConfig(CommandContext<CommandSourceStack> c) {
        String key = StringArgument.getString(c, "key");
        try {
            say(c, key + " = " + SeasonsConfig.getValue(key));
            return 1;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("Unknown setting " + key));
            return 0;
        }
    }

    private static int setConfig(CommandContext<CommandSourceStack> c) {
        String key = StringArgument.getString(c, "key");
        String value = StringArgument.getString(c, "value");
        try {
            if (key.equals("daysPerSeason")) {
                // Keep the same point in the year rather than jumping to another season.
                int days = Integer.parseInt(value);
                if (days < 1 || days > 365) throw new IllegalArgumentException("daysPerSeason must be between 1 and 365");
                WeatherController.setDaysPerSeason(c.getSource().getServer(), days);
            } else {
                SeasonsConfig.setValue(key, value);
            }
            say(c, key + " = " + SeasonsConfig.getValue(key));
            WeatherController.syncAll(c.getSource().getServer());
            return 1;
        } catch (IllegalArgumentException e) {
            c.getSource().sendFailure(Component.literal(e instanceof NumberFormatException
                    ? key + " needs a number, not " + value : e.getMessage()));
            return 0;
        } catch (Exception e) {
            c.getSource().sendFailure(Component.literal("Unknown setting " + key));
            return 0;
        }
    }
}
