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
package de.steamwar.fightsystem.report;

import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.events.FightSavedEvent;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.OneShotStateDependent;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.linkage.Linked;
import de.steamwar.sql.SchematicLock;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.List;

/**
 * Links the schematics locked during a fight to it. A fight only gets its id when it is over.
 */
@Linked
public class FightLocks implements Listener {

    private static final boolean FIGHT = ArenaMode.Normal.contains(Config.mode) || ArenaMode.Event.contains(Config.mode);

    private static CurrentFight currentFight = new CurrentFight();

    public FightLocks() {
        new OneShotStateDependent(FIGHT, FightState.PostSchemSetup, () -> currentFight = new CurrentFight());
        new StateDependentListener(FIGHT, FightState.All, this);
    }

    // After the reports are linked, because the proxy announces the lock together with their replays
    @EventHandler(priority = EventPriority.MONITOR)
    public void onFightSaved(FightSavedEvent event) {
        currentFight.saved(event.getFightId());
    }

    /**
     * Has to be called on the main thread.
     */
    public static CurrentFight current() {
        return currentFight;
    }

    public static class CurrentFight {

        private final List<Integer> locks = new ArrayList<>();
        private volatile Integer id = Config.ReplayID > 0 ? Config.ReplayID : null;

        private void saved(int fightId) {
            id = fightId;
            if (!locks.isEmpty()) SchematicLock.setFight(locks, fightId);
        }

        /**
         * Can be called on any thread.
         *
         * @param user   who locks the schematic, null if it is locked automatically
         * @param reason null if it is locked automatically
         */
        public SchematicLock.Origin origin(SchematicLock.Cause cause, SteamwarUser user, String reason) {
            Integer fight = id;
            return new SchematicLock.Origin(cause, user, reason, fight, FIGHT && fight == null);
        }

        /**
         * Has to be called on the main thread.
         *
         * @param lock   the id of the new lock, null if the schematic was not locked
         * @param origin the origin the lock was created with
         */
        public void add(Integer lock, SchematicLock.Origin origin) {
            if (lock == null || !origin.getFightRunning()) return;

            if (id == null) {
                locks.add(lock);
            } else {
                SchematicLock.setFight(List.of(lock), id);
            }
        }
    }
}
