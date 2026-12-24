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
import de.steamwar.sql.Fight;
import de.steamwar.sql.NodeData;
import de.steamwar.sql.SchematicNode;

import java.io.IOException;
import java.time.Instant;

/**
 * A replay contains the played schematic but not its revision.
 */
public class ReplayVersion {

    private ReplayVersion() {
    }

    /**
     * Compares the content with all revisions that existed at the start of the fight, so it must not run on the main thread.
     *
     * @return the newest revision with this content, 0 if there is none
     */
    public static int find(SchematicNode node, byte[] contentHash) throws IOException {
        Instant fightStart = Fight.getById(Config.ReplayID).getStartTime().toInstant();
        for (int revision = NodeData.getRevisions(node); revision > 0; revision--) {
            NodeData data = NodeData.get(node, revision);
            // The same content can be saved again after the fight
            boolean existed = !data.getCreatedAt().getValue().isAfter(fightStart);
            if (existed && EmbeddedSchematic.matches(contentHash, data)) return revision;
        }
        return 0;
    }
}
