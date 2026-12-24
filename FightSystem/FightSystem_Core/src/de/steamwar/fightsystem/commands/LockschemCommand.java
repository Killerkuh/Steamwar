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

package de.steamwar.fightsystem.commands;

import de.steamwar.command.SWCommandUtils;
import de.steamwar.command.TypeMapper;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.listener.Check;
import de.steamwar.fightsystem.report.FightLocks;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.linkage.Linked;
import de.steamwar.sql.*;
import net.md_5.bungee.api.ChatMessageType;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Collections;

/**
 * Queues the schematic of a team for a recheck. It stays playable, only -f takes it out of play at once.
 */
@Linked
public class LockschemCommand extends FightSWCommand {

    public LockschemCommand() {
        super(ArenaMode.All, FightState.Schem, "lockschem");
        // The linker of the FightSystem does not set it, without it a missing reason would show nothing
        setMessage(FightSystem.getMessage());
    }

    @Override
    protected boolean hasPerm(Player player, SteamwarUser user) {
        return user.hasPerm(UserPerm.CHECK) || mayForce(user, Config.GameModeConfig);
    }

    private static boolean mayForce(SteamwarUser user, GameModeConfig<?, ?> mode) {
        return user.hasPerm(UserPerm.MODERATION) || Check.checkPermission(user, mode);
    }

    @Register(description = "LOCKSCHEM_HELP")
    public void lock(@Validator Player player, FightTeam team, @ErrorMessage(value = "LOCKSCHEM_NO_REASON", allowEAs = false) @Mapper("reason") String... reason) {
        lock(player, team, String.join(" ", reason), false);
    }

    @Register(value = "-f", description = "LOCKSCHEM_FORCE_HELP")
    public void forceLock(@Validator Player player, FightTeam team, @ErrorMessage(value = "LOCKSCHEM_NO_REASON", allowEAs = false) @Mapper("reason") String... reason) {
        lock(player, team, String.join(" ", reason), true);
    }

    private void lock(Player player, FightTeam team, String reason, boolean force) {
        int schematic = team.getSchematic();
        FightLocks.CurrentFight fight = FightLocks.current();

        Bukkit.getScheduler().runTaskAsynchronously(FightSystem.getPlugin(), () -> {
            SteamwarUser user = SteamwarUser.get(player.getUniqueId());
            SchematicLock.Origin origin = fight.origin(SchematicLock.Cause.COMMAND, user, reason);
            Result result = lock(schematic, user, origin, force);

            Bukkit.getScheduler().runTask(FightSystem.getPlugin(), () -> {
                fight.add(result.lock, origin);
                FightSystem.getMessage().sendPrefixless(result.message, player, ChatMessageType.ACTION_BAR);
                // The owner of a soft locked schematic only sees it in the schematic GUI
                if (result.lock != null && force) team.broadcastSystem("LOCKSCHEM_LOCKED_BY", player.getName());
            });
        });
    }

    private static Result lock(int schematic, SteamwarUser user, SchematicLock.Origin origin, boolean force) {
        SchematicNode node = schematic == 0 ? null : SchematicNode.byId(schematic);
        if (node == null) return new Result("LOCKSCHEM_NO_SCHEMATIC", null);

        // Some modes also allow schematics of other modes, those have their own checkers. A locked one has the check type
        SchematicType type = node.getSchemtype();
        GameModeConfig<?, ?> mode = GameModeConfig.getBySchematicType(type);
        if (force && !mayForce(user, mode == null ? Config.GameModeConfig : mode)) return new Result("LOCKSCHEM_NO_FORCE", null);
        if (!type.fightType()) return new Result("LOCKSCHEM_NOT_LOCKABLE", null);
        if (!force && !type.hasCheck()) return new Result("LOCKSCHEM_NO_CHECK", null);

        Integer lock = force ? node.lockHard(type, origin) : node.queueSoft(type, origin);
        if (lock == null) return new Result("LOCKSCHEM_NOT_LOCKABLE", null);
        return new Result(force ? "LOCKSCHEM_LOCKED" : "LOCKSCHEM_QUEUED", lock);
    }

    @ClassMapper(value = FightTeam.class, local = true)
    public TypeMapper<FightTeam> teamMapper() {
        return new FightTeamMapper();
    }

    /**
     * The framework takes a command that ends with plain strings for a help page and hides its errors and description.
     */
    @Mapper(value = "reason", local = true)
    public TypeMapper<String> reasonMapper() {
        return SWCommandUtils.createMapper(s -> s, s -> Collections.emptyList());
    }

    /**
     * @param lock the id of the new lock, null if the schematic was not locked
     */
    private record Result(String message, Integer lock) {
    }
}
