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
package de.steamwar.fightsystem.ai.crew;

import de.steamwar.fightsystem.states.FightState;

/**
 * What a bot does at the moment or why it does nothing, for those who watch it.
 *
 * @param key of the message without the prefix, for actions the name of their kind
 * @param station where it does that, can be null
 * @param way how many blocks it still has to walk
 */
record BotStatus(String key, StationRun station, int way) {

    static BotStatus of(CrewAI bot, long now) {
        Crew crew = bot.getCrew();
        if (crew == null) return new BotStatus("WAIT_START", null, 0);

        Task task = bot.getTask();
        int way = bot.getPath().size();
        if (task == null) {
            StationRun own = crew.getStation(bot);
            return new BotStatus(reason(bot, own), own, 0);
        }

        StationRun station = task.source() instanceof StationRun run ? run : null;
        if (bot.isGettingReady()) return new BotStatus("WAIT_READY", station, way);
        if (way == 0) {
            if (task.kind() == Action.Kind.FLEE) return new BotStatus("WAIT_EXPLOSION", null, 0);
            if (!task.source().isDue(now)) return new BotStatus("WAIT_DELAY", station, 0);
            if (task.kind() == Action.Kind.TRIGGER && station != null && crew.isEvacuating(station)) return new BotStatus("WAIT_EVACUATION", station, 0);
        }
        return new BotStatus(task.kind().name(), station, way);
    }

    boolean isWaiting() {
        return key.startsWith("WAIT_");
    }

    private static String reason(CrewAI bot, StationRun own) {
        if (!FightState.infight()) return "WAIT_START";
        if (own != null) return own.isWaitingForChamber() ? "WAIT_CHAMBER" : "WAIT_OTHERS";
        return bot.getTnt() == 0 ? "WAIT_TNT" : "WAIT_NOTHING";
    }
}
