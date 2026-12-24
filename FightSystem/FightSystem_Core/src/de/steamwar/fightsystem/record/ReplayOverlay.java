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

package de.steamwar.fightsystem.record;

import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.detection.DetectionGeometry;
import de.steamwar.fightsystem.fight.FightSchematic;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.overlay.OverlayAccess;
import de.steamwar.overlay.OverlayContent;
import de.steamwar.overlay.OverlaySide;
import de.steamwar.overlay.SchematicOverlay;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.UserPerm;
import org.bukkit.entity.Player;

import java.io.IOException;

/**
 * Shows the index of the played schematics in the admin replay. Must not be used anywhere else, opponents and spectators
 * may never see it.
 */
public class ReplayOverlay {

    public static final boolean ENABLED = Config.adminReplay() && Config.GameModeConfig.SelfCheck.Enabled;

    private final SchematicOverlay overlay = new SchematicOverlay(FightSystem.getPlugin(), ReplayOverlay::access);

    ReplayOverlay() {
    }

    /**
     * The same right as for the admin replay itself, see TestJoin.
     */
    private static OverlayAccess access(Player player) {
        return SteamwarUser.get(player.getUniqueId()).hasPerm(UserPerm.MODERATION) ? OverlayAccess.ALL : OverlayAccess.NONE;
    }

    void schematicPasted(FightTeam team) {
        FightSchematic schematic = team.getFightSchematic();
        int id = schematic.getId();
        byte[] contentHash = schematic.getContentHash();
        overlay.load(new OverlaySide(team::getColoredName, DetectionGeometry.frame(team)), () -> load(id, contentHash));
    }

    private static OverlayContent load(int schematicId, byte[] contentHash) throws IOException {
        SchematicNode node = SchematicNode.byId(schematicId);
        if (node == null) return OverlayContent.Missing.SCHEMATIC;
        // Old replays do not contain the schematic
        if (contentHash == null) return OverlayContent.Missing.VERSION;

        int version = ReplayVersion.find(node, contentHash);
        if (version == 0) return OverlayContent.Missing.VERSION;
        return OverlayContent.load(node, version, Config.ReplayID);
    }

    public void toggle(Player player) {
        overlay.toggle(player);
    }

    void close() {
        overlay.close();
    }
}
