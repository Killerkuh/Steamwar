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
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.world.block.BlockState;
import de.steamwar.bausystem.features.shipyard.hull.HullPart;
import de.steamwar.bausystem.features.shipyard.hull.VoxelModel;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.utils.PasteBuilder;
import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntityServer;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Lets the parts of a hull fly in from above, starting at the keel. The world is only changed once at the end,
 * so the hull is a single step in the history of the region and nothing remains if the launch is aborted.
 */
class ShipyardLaunch {

    private static final int BUILD_TICKS = 140;
    private static final int FLY_TICKS = 14;
    private static final float FLY_HEIGHT = 16;
    /**
     * Clients have to know a part at its start position before it can fly to its end position.
     */
    private static final int WAIT_TICKS = 2;

    private record Part(RBlockDisplay display, VoxelModel.Box box, int startTick) {
    }

    private final REntityServer server = new REntityServer();
    private final ShipyardPlan plan;
    private final Region region;
    private final World world;
    private final Map<HullPart, BlockData> blocks;
    private final Clipboard clipboard;
    private final int partsPerTick;

    private final Deque<Part> waiting = new ArrayDeque<>();
    private int nextBox = 0;
    private int tick = 0;
    private int landedTick = -1;

    ShipyardLaunch(ShipyardPlan plan, Region region, World world) throws WorldEditException {
        this.plan = plan;
        this.region = region;
        this.world = world;
        this.blocks = ShipyardHologram.blocks(plan.blueprint().palette());
        this.clipboard = createClipboard();
        this.partsPerTick = Math.ceilDiv(plan.boxes().size(), BUILD_TICKS);
        Bukkit.getOnlinePlayers().forEach(server::addPlayer);
    }

    private Clipboard createClipboard() throws WorldEditException {
        Map<HullPart, BlockState> states = new EnumMap<>(HullPart.class);
        blocks.forEach((part, block) -> states.put(part, BukkitAdapter.adapt(block)));

        VoxelModel model = plan.model();
        Clipboard result = new BlockArrayClipboard(new CuboidRegion(BlockVector3.ZERO, BlockVector3.at(model.sizeX() - 1, model.sizeY() - 1, model.sizeZ() - 1)));
        for (VoxelModel.Box box : plan.boxes()) {
            BlockState state = states.get(box.part());
            for (int y = box.y(); y < box.y() + box.sizeY(); y++) {
                for (int z = box.z(); z < box.z() + box.sizeZ(); z++) {
                    for (int x = box.x(); x < box.x() + box.sizeX(); x++) {
                        result.setBlock(BlockVector3.at(x, y, z), state);
                    }
                }
            }
        }
        return result;
    }

    /**
     * @return true once the hull is built
     */
    boolean tick() {
        tick++;
        while (!waiting.isEmpty() && waiting.peek().startTick() <= tick) {
            Part part = waiting.poll();
            part.display().setInterpolationDelay(0);
            part.display().setTransform(ShipyardHologram.fullSizeTransform(part.box()));
        }

        List<VoxelModel.Box> boxes = plan.boxes();
        int end = Math.min(boxes.size(), nextBox + partsPerTick);
        for (; nextBox < end; nextBox++) {
            spawn(boxes.get(nextBox));
        }
        if (nextBox < boxes.size()) {
            if (tick % 4 == 0) weld(boxes.get(nextBox));
            return false;
        }

        if (landedTick == -1) landedTick = tick + WAIT_TICKS + FLY_TICKS + 4;
        if (tick < landedTick) return false;
        paste();
        celebrate();
        return true;
    }

    private void spawn(VoxelModel.Box box) {
        RBlockDisplay display = new RBlockDisplay(server, ShipyardHologram.location(plan, box, world));
        display.setTransform(ShipyardHologram.transform(
                new Vector3f(box.sizeX() / 2F, FLY_HEIGHT, box.sizeZ() / 2F),
                new Vector3f(0.05F)
        ));
        display.setInterpolationDuration(FLY_TICKS);
        display.setBrightness(ShipyardHologram.BRIGHTNESS);
        display.setViewRange(ShipyardHologram.FULL_SIZE_VIEW_RANGE);
        display.setBlock(blocks.get(box.part()));
        waiting.add(new Part(display, box, tick + WAIT_TICKS));
    }

    private void weld(VoxelModel.Box box) {
        Location location = ShipyardHologram.location(plan, box, world).add(box.sizeX() / 2.0, box.sizeY(), box.sizeZ() / 2.0);
        world.spawnParticle(Particle.ELECTRIC_SPARK, location, 20, box.sizeX() / 4.0, 0.3, box.sizeZ() / 4.0, 0.1);
        float progress = nextBox / (float) plan.boxes().size();
        world.playSound(location, Sound.BLOCK_SMITHING_TABLE_USE, 2, 0.6F + 0.8F * progress);
    }

    private void paste() {
        VoxelModel model = plan.model();
        PasteBuilder pasteBuilder = new PasteBuilder(new PasteBuilder.ClipboardProviderImpl(clipboard))
                .pastePoint(plan.origin().add(model.sizeX() / 2, 0, model.sizeZ() / 2))
                .ignoreAir(true);
        region.getHistory().remember(pasteBuilder.run());
    }

    private void celebrate() {
        VoxelModel model = plan.model();
        Location center = plan.origin().add(model.sizeX() / 2, model.sizeY(), model.sizeZ() / 2).toLocation(world);
        world.playSound(center, Sound.ITEM_GOAT_HORN_SOUND_0, 6, 0.8F);
        world.playSound(center, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 6, 1);
        world.spawnParticle(Particle.FIREWORK, center, 300, model.sizeX() / 4.0, 2, model.sizeZ() / 4.0, 0.15);
    }

    void addPlayer(Player player) {
        server.addPlayer(player);
    }

    void close() {
        server.close();
    }
}
