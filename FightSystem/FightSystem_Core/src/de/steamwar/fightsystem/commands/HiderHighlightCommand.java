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

package de.steamwar.fightsystem.commands;

import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntity;
import de.steamwar.entity.REntityServer;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.utils.FightHullHider;
import de.steamwar.fightsystem.utils.Region;
import de.steamwar.hullhider.HullRegion;
import de.steamwar.linkage.Linked;
import de.steamwar.techhider.ObfuscationConfig;
import de.steamwar.visibility.OcclusionGrid;
import de.steamwar.visibility.OcclusionModel;
import de.steamwar.visibility.SolverType;
import de.steamwar.visibility.VoxelVisSolver;
import de.steamwar.visibility.Visibility;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.BitSet;

@Linked
public class HiderHighlightCommand extends FightSWCommand {

    private static final BlockData HIGHLIGHT = Material.RED_STAINED_GLASS.createBlockData();
    private static final Transformation TRANSFORM = new Transformation(new Vector3f(-0.005f), new Quaternionf(), new Vector3f(1.01f), new Quaternionf());

    private final REntityServer entityServer = new REntityServer();

    public HiderHighlightCommand() {
        super(ArenaMode.Check, FightState.All, "hiderhighlight");
    }

    @Register
    public void execute(Player player) {
        if (entityServer.getPlayers().contains(player)) {
            entityServer.removePlayer(player);
            FightSystem.getMessage().send("HIDERHIGHLIGHT_OFF", player);
            return;
        }

        // The ray solver is too coarse to judge a schematic by
        if (!VoxelVisSolver.isAvailable()) {
            FightSystem.getMessage().send("HIDERHIGHLIGHT_UNAVAILABLE", player);
            return;
        }

        entityServer.getEntities().forEach(REntity::die);
        // The extension area around the schematic, without the ground below the arena floor
        Region region = Fight.getBlueTeam().getExtendRegion().intersection(Config.PlayerRegion);
        HullRegion hullRegion = region.toHullRegion();
        ObfuscationConfig obfuscation = FightSystem.getHullHider().getObfuscation();

        BitSet targets = hiddenWithoutFullHitbox(hullRegion, obfuscation);
        // The ones a player outside the region could see glow
        OcclusionGrid grid = OcclusionGrid.read(Config.world, hullRegion, new OcclusionModel(obfuscation));
        BitSet visible = Visibility.visibleTargets(SolverType.VOXELVIS, grid, FightHullHider.isGroundVisible(region), targets);

        for (int index = targets.nextSetBit(0); index >= 0; index = targets.nextSetBit(index + 1)) {
            RBlockDisplay display = new RBlockDisplay(entityServer, new Location(Config.world, hullRegion.indexX(index), hullRegion.indexY(index), hullRegion.indexZ(index)));
            display.setBlock(HIGHLIGHT);
            display.setTransform(TRANSFORM);
            display.setGlowing(visible.get(index));
        }

        entityServer.addPlayer(player);
        FightSystem.getMessage().send("HIDERHIGHLIGHT_ON", player, visible.cardinality(), targets.cardinality());
    }

    /**
     * @return the indices of the blocks the techhider hides without them having a full hitbox, as they change their shape when hidden
     */
    private static BitSet hiddenWithoutFullHitbox(HullRegion region, ObfuscationConfig obfuscation) {
        ServerLevel level = ((CraftWorld) Config.world).getHandle();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BitSet targets = new BitSet(region.volume());

        region.forEach((x, y, z) -> {
            BlockState state = level.getBlockState(pos.set(x, y, z));
            if (obfuscation.hidesBlockState(state) && !state.isCollisionShapeFullBlock(level, pos)) {
                targets.set(region.toIndex(x, y, z));
            }
        });
        return targets;
    }
}
