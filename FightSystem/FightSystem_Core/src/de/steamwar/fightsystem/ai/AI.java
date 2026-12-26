/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.fightsystem.ai;

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.fight.JoinRequest;
import de.steamwar.fightsystem.listener.Chat;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.OneShotStateDependent;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Villager;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public abstract class AI {

    private static final Map<UUID, AI> ais = new HashMap<>();

    static {
        new OneShotStateDependent(ArenaMode.AntiReplay, FightState.Spectate, () -> {
            ais.values().forEach(AI::stop);
            ais.clear();
        });
    }

    public static AI getAI(UUID uuid) {
        return ais.get(uuid);
    }

    @Getter
    protected final FightTeam team;
    @Getter
    private final LivingEntity entity;
    private final BukkitTask task;

    protected AI(FightTeam team, SteamwarUser user) {
        this.team = team;

        entity = (LivingEntity) Config.world.spawnEntity(Config.SpecSpawn, EntityType.VILLAGER);
        entity.setCustomName(user.getUserName());
        ((Villager) entity).setAware(false);

        task = Bukkit.getScheduler().runTaskTimer(FightSystem.getPlugin(), this::run, 1, 1);
        ais.put(entity.getUniqueId(), this);
        team.addMember(entity, user);

        if (FightState.Schem.contains(FightState.getFightState())) {
            Bukkit.getScheduler().runTask(FightSystem.getPlugin(), () -> schematic(team.getClipboard()));
        }
    }

    /**
     * Called by the constructor if the AI becomes the leader, fields of subclasses are not available yet.
     */
    public abstract SchematicNode chooseSchematic();

    public abstract void schematic(Clipboard clipboard);

    public boolean acceptJoinRequest(JoinRequest.Enquirer enquirer, FightTeam team) {
        return true;
    }

    /**
     * Called every tick.
     */
    protected abstract void plan();

    public void stop() {
        if (!entity.isDead()) entity.remove();
        if (!task.isCancelled()) task.cancel();
    }

    public void setReady() {
        if (FightState.getFightState() != FightState.POST_SCHEM_SETUP) return;
        if (team.getLeader().getEntity() != entity) return;
        team.setReady(true);
    }

    public void chat(String message) {
        FightSystem.getPlugin().getLogger().log(Level.INFO, () -> entity.getName() + "» " + message);
        Chat.broadcastChat("PARTICIPANT_CHAT", team.getColoredName(), entity.getName(), message);
    }

    private void run() {
        try {
            plan();
        } catch (Throwable t) {
            stop();
            throw t;
        }
    }
}
