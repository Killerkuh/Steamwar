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
package de.steamwar.velocitycore;

import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.sql.*;
import lombok.experimental.UtilityClass;
import net.kyori.adventure.text.event.ClickEvent;

import java.util.List;

/**
 * Tells owners once that they can approve a schematic themselves that still waits for a checker. The SchematicSystem
 * shows the same in the schematic information for as long as it applies.
 */
@UtilityClass
public class SelfCheckHint {

    /**
     * When the player got the last hint, in milliseconds
     */
    private static final String LAST_HINT = "SelfCheckHint";

    public static void send(Chatter chatter) {
        SteamwarUser user = chatter.user();
        List<SchematicNode> waiting = ArenaMode.getAllModes().stream()
                .filter(mode -> mode.SelfCheck.Enabled && mode.Schematic.Type.hasCheck() && ServerStarter.supportsSelfCheck(mode))
                .flatMap(mode -> SchematicNode.getAllSchematicsOfType(user.getId(), mode.Schematic.Type.checkType().toDB()).stream()
                        .filter(schematic -> SchemCheckEscalation.canReplaceManualCheck(schematic, mode)))
                .toList();
        if (waiting.isEmpty()) return;

        String lastHint = UserConfig.getConfig(user.getId(), LAST_HINT);
        List<SchematicNode> submittedSince = waiting.stream()
                .filter(schematic -> lastHint == null || schematic.getLastUpdate().getTime() > Long.parseLong(lastHint))
                .toList();
        if (submittedSince.isEmpty()) return;

        for (SchematicNode schematic : submittedSince) {
            String path = schematic.generateBreadcrumbs(user);
            chatter.system("SELFCHECK_HINT", new Message("SELFCHECK_HINT_HOVER"), ClickEvent.suggestCommand("/schem info " + path), path);
        }
        UserConfig.updatePlayerConfig(user.getId(), LAST_HINT, String.valueOf(System.currentTimeMillis()));
    }
}
