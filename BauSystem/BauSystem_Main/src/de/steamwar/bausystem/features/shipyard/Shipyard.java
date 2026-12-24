/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.bausystem.features.shipyard;

import com.sk89q.worldedit.WorldEditException;
import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.Permission;
import de.steamwar.bausystem.features.shipyard.hull.Blueprint;
import de.steamwar.bausystem.features.shipyard.hull.BowDirection;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.region.RegionUtils;
import de.steamwar.core.SWPlayer;
import lombok.Getter;
import net.md_5.bungee.api.chat.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The open shipyard of a player: a hologram of a generated hull and the console to change and build it.
 */
class Shipyard implements SWPlayer.Component {

    private static final int MAX_HISTORY = 50;
    /**
     * Players spam the buttons, but every new hologram is a lot of packets.
     */
    private static final int MIN_REFRESH_TICKS = 5;

    private final Player owner;
    private final Region region;
    private final World world;
    private final ShipyardPlan.Dock dock;
    private final Location hologramLocation;
    private final ShipyardConsole console;
    private final Deque<Blueprint> history = new ArrayDeque<>();

    @Getter
    private Blueprint blueprint;
    @Getter
    private BowDirection direction;

    private ShipyardPlan plan = null;
    private ShipyardHologram miniature = null;
    private ShipyardHologram fullSize = null;
    private ShipyardLaunch launch = null;

    private boolean showFullSize = false;
    private boolean outdated = true;
    private boolean generating = false;
    private boolean overwriteConfirmed = false;
    private boolean closed = false;
    private int tick = 0;
    private int refreshTick = -MIN_REFRESH_TICKS;

    Shipyard(Player owner, Region region, Blueprint blueprint) {
        this.owner = owner;
        this.region = region;
        this.world = owner.getWorld();
        this.dock = ShipyardPlan.Dock.of(region);
        this.blueprint = blueprint;
        this.direction = dock.sizeX() >= dock.sizeZ() ? BowDirection.EAST : BowDirection.SOUTH;

        Location location = owner.getLocation();
        double yaw = Math.toRadians(location.getYaw());
        Vector forward = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        this.hologramLocation = location.clone().add(forward.clone().multiply(5.5)).add(right.clone().multiply(-1)).add(0, 0.6, 0);
        Location consoleLocation = location.clone().add(forward.multiply(2.3)).add(right.multiply(1.6)).add(0, 0.3, 0);
        this.console = new ShipyardConsole(this, owner, consoleLocation, location);
    }

    @Override
    public void onUnmount(SWPlayer player) {
        closed = true;
        console.close();
        if (miniature != null) miniature.close();
        if (fullSize != null) fullSize.close();
        if (launch != null) launch.close();
    }

    void addPlayer(Player player) {
        console.addPlayer(player);
        if (miniature != null) miniature.addPlayer(player);
        if (fullSize != null) fullSize.addPlayer(player);
        if (launch != null) launch.addPlayer(player);
    }

    void tick() {
        tick++;
        if (tick % 20 == 0 && Region.getRegion(owner.getLocation()) != region) {
            close();
            return;
        }

        console.tick();
        if (miniature != null) miniature.tick(tick);
        if (launch != null) {
            tickLaunch();
        } else if (outdated && !generating && tick - refreshTick >= MIN_REFRESH_TICKS) {
            generate();
        }
    }

    private void generate() {
        outdated = false;
        generating = true;
        Blueprint current = blueprint;
        BowDirection currentDirection = direction;
        CompletableFuture.supplyAsync(() -> ShipyardPlan.create(current, currentDirection, dock))
                .whenCompleteAsync((result, throwable) -> {
                    generating = false;
                    if (throwable != null) {
                        BauSystem.getInstance().getLogger().log(Level.SEVERE, "Could not generate the hull " + current.toCode(), throwable);
                        return;
                    }
                    if (!closed) show(result);
                }, runnable -> Bukkit.getScheduler().runTask(BauSystem.getInstance(), runnable));
    }

    private void show(ShipyardPlan result) {
        plan = result;
        refreshTick = tick;

        ShipyardHologram previous = miniature;
        miniature = ShipyardHologram.miniature(plan, hologramLocation, previous == null ? 0 : previous.getYaw());
        if (previous != null) previous.close();
        showFullSize();
    }

    private void showFullSize() {
        ShipyardHologram previous = fullSize;
        fullSize = showFullSize && plan != null ? ShipyardHologram.fullSize(plan, world) : null;
        if (previous != null) previous.close();
    }

    boolean canUse(Player player) {
        if (launch != null) return false;
        if (Permission.BUILD.hasPermission(player)) return true;
        BauSystem.MESSAGE.send("NO_PERMISSION", player);
        return false;
    }

    private void setBlueprint(Blueprint blueprint) {
        this.blueprint = blueprint;
        changed();
    }

    private void changed() {
        outdated = true;
        overwriteConfirmed = false;
        console.update();
        world.playSound(hologramLocation, Sound.UI_BUTTON_CLICK, 0.4F, 1.4F);
    }

    private void remember() {
        history.push(blueprint);
        if (history.size() > MAX_HISTORY) history.removeLast();
    }

    void change(ShipyardSetting setting, int step) {
        remember();
        setBlueprint(setting.change(blueprint, step));
    }

    void turn(int step) {
        direction = ShipyardSetting.next(BowDirection.values(), direction, step);
        changed();
    }

    void randomize() {
        remember();
        setBlueprint(Blueprint.random(ThreadLocalRandom.current()));
    }

    void back() {
        if (history.isEmpty()) return;
        setBlueprint(history.pop());
    }

    void load(Blueprint blueprint) {
        if (launch != null) return;
        remember();
        setBlueprint(blueprint);
    }

    void toggleFullSize() {
        showFullSize = !showFullSize;
        showFullSize();
    }

    void sendCode() {
        sendCode("SHIPYARD_CODE");
    }

    private void sendCode(String message) {
        String command = "/shipyard " + blueprint.toCode();
        BauSystem.MESSAGE.send(message, owner, BauSystem.MESSAGE.parse("SHIPYARD_CODE_HOVER", owner), new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, command), blueprint.name(), command);
    }

    void launch() {
        // The hull that is built has to be the one that is shown
        if (plan == null || outdated || generating) return;

        int overwritten = countOverwrittenBlocks();
        if (overwritten > 0 && !overwriteConfirmed) {
            overwriteConfirmed = true;
            BauSystem.MESSAGE.send("SHIPYARD_OVERWRITE", owner, overwritten);
            return;
        }

        try {
            launch = new ShipyardLaunch(plan, region, world);
        } catch (WorldEditException e) {
            BauSystem.getInstance().getLogger().log(Level.SEVERE, "Could not launch the hull " + blueprint.toCode(), e);
            BauSystem.MESSAGE.send("SHIPYARD_LAUNCH_FAILED", owner);
            return;
        }
        showFullSize = false;
        showFullSize();
        RegionUtils.actionBar(region, "SHIPYARD_LAUNCHING", blueprint.name());
    }

    private int countOverwrittenBlocks() {
        int[] count = {0};
        plan.model().forEachBlock((x, y, z, part) -> {
            Material material = world.getType(plan.origin().getX() + x, plan.origin().getY() + y, plan.origin().getZ() + z);
            if (!material.isAir() && material != Material.WATER) count[0]++;
        });
        return count[0];
    }

    private void tickLaunch() {
        if (!launch.tick()) return;

        RegionUtils.message(region, "SHIPYARD_LAUNCHED", blueprint.name(), blueprint.toCode());
        close();
    }

    /**
     * The code is sent to the owner, so nothing is lost by closing the shipyard.
     */
    void close() {
        sendCode("SHIPYARD_CLOSED");
        SWPlayer.of(owner).removeComponent(Shipyard.class);
    }
}
