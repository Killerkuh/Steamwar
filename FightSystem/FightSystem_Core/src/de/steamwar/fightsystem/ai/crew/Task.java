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

import de.steamwar.fightsystem.ai.nav.Cell;

/**
 * An action for a single bot.
 *
 * @param source who gets told about the outcome
 * @param round tells apart reports for work which was abandoned in the meantime
 */
public record Task(Source source, Action action, int round) {

    public interface Source {

        void report(Task task, Action.Outcome outcome, long now);

        /**
         * @return whether the claimed task still makes sense
         */
        default boolean isWanted(Task task) {
            return true;
        }

        /**
         * @return whether the claimed task may be done already, until then the bot only gets ready
         */
        default boolean isDue(long now) {
            return true;
        }

        /**
         * The bot can no longer work on the task, somebody else should.
         */
        default void release(Task task) {
        }
    }

    public Action.Kind kind() {
        return action.kind();
    }

    public Cell cell() {
        return action.cell();
    }
}
