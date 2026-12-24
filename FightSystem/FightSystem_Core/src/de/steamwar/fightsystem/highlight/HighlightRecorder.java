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

package de.steamwar.fightsystem.highlight;

import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.events.TeamDeathEvent;
import de.steamwar.fightsystem.fight.FightPlayer;
import de.steamwar.fightsystem.listener.Recording;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.OneShotStateDependent;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.fightsystem.states.StateDependentTask;
import de.steamwar.linkage.Linked;
import lombok.Getter;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.block.CraftBlock;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityExplodeEvent;

import java.util.Set;

/**
 * Feeds the {@link HighlightTape} during live fights. Replays feed it from the {@link de.steamwar.fightsystem.record.PacketProcessor}.
 */
@Linked
public class HighlightRecorder implements Listener {

    // The deciding salvo often continues to explode after the fight ended
    private static final Set<FightState> STATES = Set.of(FightState.RUNNING, FightState.SPECTATE);

    @Getter
    private static HighlightTape tape = startTape();

    public static HighlightTape startTape() {
        tape = new HighlightTape(HighlightRecorder::sideAt);
        return tape;
    }

    private static Side sideAt(double x, double y, double z) {
        Location location = new Location(Config.world, x, y, z);
        if (Config.BlueExtendRegion.inRegion(location)) return Side.BLUE;
        if (Config.RedExtendRegion.inRegion(location)) return Side.RED;
        return Side.NONE;
    }

    public HighlightRecorder() {
        new OneShotStateDependent(ArenaMode.NotOnBau, FightState.Running, HighlightRecorder::startTape);
        new StateDependentListener(ArenaMode.NotOnBau, STATES, this);
        new StateDependentTask(ArenaMode.NotOnBau, STATES, () -> {
            tape.tick();
            if (tape.isFinished()) return;
            Recording.iterateOverEntities(Recording.primedTnt::isInstance, this::track);
        }, 1, 1);
    }

    private void track(Entity tnt) {
        Location location = tnt.getLocation();
        tape.launch(tnt.getEntityId());
        tape.move(tnt.getEntityId(), location.getX(), location.getY(), location.getZ());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplosion(EntityExplodeEvent e) {
        if (e.getEntityType() != EntityType.TNT) return;

        Location location = e.getLocation();
        tape.explode(e.getEntity().getEntityId(), location.getX(), location.getY(), location.getZ());
        for (Block block : e.blockList()) {
            if (block.isEmpty() || block.isLiquid()) continue;
            tape.removeBlock(block.getX(), block.getY(), block.getZ(), net.minecraft.world.level.block.Block.getId(((CraftBlock) block).getNMS()));
        }
    }

    @EventHandler
    public void onDeath(TeamDeathEvent e) {
        FightPlayer fightPlayer = e.getFightPlayer();
        // Players leaving the fight are out as well, but not dead
        if (!fightPlayer.getEntity().isDead()) return;

        tape.casualty(fightPlayer.getEntity().getName(), fightPlayer.getTeam().isBlue() ? Side.BLUE : Side.RED);
    }
}
