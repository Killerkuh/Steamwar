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
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.events.FightSavedEvent;
import de.steamwar.fightsystem.events.TeamLeaveEvent;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightSchematic;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.record.EmbeddedSchematic;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.OneShotStateDependent;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.linkage.Linked;
import de.steamwar.sql.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Decides which reports are valid, stores them and queues the schematic for a recheck at the threshold.
 */
@Linked
public class SchematicReports implements Listener {

    private static final boolean REPLAY = Config.ReplayID > 0 && ArenaMode.Replay.contains(Config.mode);
    private static final boolean FIGHT = ArenaMode.Normal.contains(Config.mode) || ArenaMode.Event.contains(Config.mode);

    static final boolean ENABLED = Config.GameModeConfig.SelfCheck.Enabled && (REPLAY || FIGHT);
    static final Set<FightState> STATES = REPLAY ? FightState.All : Collections.unmodifiableSet(EnumSet.of(FightState.RUNNING, FightState.SPECTATE));

    private static final SchematicType TYPE = Config.GameModeConfig.Schematic.Type;

    private static CurrentFight currentFight = new CurrentFight();
    // The versions shown in the replay by schematic, 0 if it is not the newest version
    private static final Map<Integer, Integer> replayVersions = new ConcurrentHashMap<>();

    public SchematicReports() {
        boolean fight = ENABLED && FIGHT;
        new OneShotStateDependent(fight, FightState.PostSchemSetup, () -> currentFight = new CurrentFight());
        new StateDependentListener(fight, FightState.All, this);
    }

    @EventHandler
    public void onTeamLeave(TeamLeaveEvent event) {
        currentFight.formerMembers.put(event.getFightPlayer().getUser().getId(), event.getFightPlayer().getTeam());
    }

    @EventHandler
    public void onFightSaved(FightSavedEvent event) {
        currentFight.id = event.getFightId();
        if (!currentFight.reports.isEmpty()) SchematicReport.setFight(currentFight.reports, event.getFightId());
    }

    /**
     * Checks if the schematic can be reported.
     *
     * @param callback called on the main thread, with null if it can be reported
     */
    static void check(Attempt attempt, Consumer<Rejection> callback) {
        runAsync(() -> {
            Rejection rejection = attempt.check();
            return () -> callback.accept(rejection);
        });
    }

    /**
     * Stores the report if it is valid.
     *
     * @param text     additional explanation, can be null
     * @param callback called on the main thread, with null if the report was stored
     */
    static void report(Attempt attempt, ReportRule rule, String text, Consumer<Rejection> callback) {
        runAsync(() -> {
            Rejection rejection = attempt.check();
            Integer report = rejection == null ? attempt.store(rule, text) : null;
            if (rejection == null && report == null) rejection = Rejection.DUPLICATE;

            Rejection result = rejection;
            return () -> {
                if (report != null && FIGHT) attempt.fight.addReport(report);
                if (attempt.lock != null) attempt.locks.add(attempt.lock, attempt.lockOrigin);
                callback.accept(result);
            };
        });
    }

    private static void runAsync(AsyncTask task) {
        Bukkit.getScheduler().runTaskAsynchronously(FightSystem.getPlugin(), () -> {
            Runnable result;
            try {
                result = task.run();
            } catch (IOException e) {
                Bukkit.getLogger().log(Level.SEVERE, "Could not process schematic report", e);
                return;
            }
            Bukkit.getScheduler().runTask(FightSystem.getPlugin(), result);
        });
    }

    private interface AsyncTask {
        Runnable run() throws IOException;
    }

    enum Rejection {
        NOT_IN_FIGHT,
        OTHER_MODE,
        OWN_TEAM,
        DUPLICATE,
        NO_SCHEMATIC,
        VERSION_UNKNOWN,
        OUTDATED,
        DELETED,
    }

    private static class CurrentFight {

        private final Map<Integer, FightTeam> formerMembers = new HashMap<>();
        private final List<Integer> reports = new ArrayList<>();
        private Integer id = null;

        private void addReport(int report) {
            if (id == null) {
                reports.add(report);
            } else {
                SchematicReport.setFight(List.of(report), id);
            }
        }
    }

    /**
     * A schematic a player wants to report. Copies the state of the fight on the main thread, so the report still belongs
     * to this fight and schematic if the next fight starts while the player chooses a rule.
     */
    static class Attempt {

        private final SteamwarUser reporter;
        private final CurrentFight fight = currentFight;
        private final FightLocks.CurrentFight locks = FightLocks.current();
        private final boolean inFight = STATES.contains(FightState.getFightState());
        private final int schematicId;
        private final byte[] contentHash;
        private final boolean playsSchematic;

        private int version;
        private SchematicNode node;
        private SchematicLock.Origin lockOrigin;
        private Integer lock;

        Attempt(Player player, FightTeam team) {
            FightSchematic schematic = team.getFightSchematic();
            reporter = SteamwarUser.get(player.getUniqueId());
            schematicId = schematic.getId();
            version = schematic.getVersion();
            contentHash = schematic.getContentHash();
            playsSchematic = FIGHT && playsSchematic(player);
        }

        private boolean playsSchematic(Player player) {
            FightTeam current = Fight.getPlayerTeam(player);
            FightTeam former = fight.formerMembers.get(reporter.getId());
            // Both teams can play the same schematic
            return current != null && current.getSchematic() == schematicId || former != null && former.getSchematic() == schematicId;
        }

        private Rejection check() throws IOException {
            if (!inFight) return Rejection.NOT_IN_FIGHT;
            if (schematicId == 0) return Rejection.NO_SCHEMATIC;
            node = SchematicNode.byId(schematicId);
            if (node == null) return Rejection.DELETED;
            // Some modes also allow schematics of other modes, those have their own rules
            if (node.getSchemtype().fightType() && !node.getSchemtype().equals(TYPE)) return Rejection.OTHER_MODE;
            if (isOwnTeam()) return Rejection.OWN_TEAM;

            if (REPLAY) {
                if (contentHash == null) return Rejection.VERSION_UNKNOWN;
                version = getReplayVersion();
            }
            if (version != NodeData.getRevisions(node)) return Rejection.OUTDATED;

            boolean duplicate = SchematicReport.get(node, version).stream().anyMatch(report -> report.getReporter() == reporter.getId());
            return duplicate ? Rejection.DUPLICATE : null;
        }

        private boolean isOwnTeam() {
            if (playsSchematic || node.getOwner() == reporter.getId()) return true;

            int team = reporter.getTeam();
            if (team != 0 && SteamwarUser.byId(node.getOwner()).getTeam() == team) return true;
            if (!REPLAY) return false;

            de.steamwar.sql.Fight fight = de.steamwar.sql.Fight.getById(Config.ReplayID);
            return FightPlayer.batchGet(List.of(Config.ReplayID)).stream()
                    .filter(fightPlayer -> fightPlayer.getUserID() == reporter.getId())
                    .map(fightPlayer -> fightPlayer.getTeam() == 1 ? fight.getBlueSchem() : fight.getRedSchem())
                    .anyMatch(schematic -> schematic != null && schematic.getValue() == schematicId);
        }

        /**
         * A replay does not store the revision. Reports against older versions have no effect, so only the newest one
         * has to be compared.
         */
        private int getReplayVersion() throws IOException {
            Integer known = replayVersions.get(schematicId);
            if (known != null) return known;

            int newest = NodeData.getRevisions(node);
            NodeData data = NodeData.get(node, newest);
            // The same content can be saved again after the fight
            boolean existed = !data.getCreatedAt().getValue().isAfter(de.steamwar.sql.Fight.getById(Config.ReplayID).getStartTime().toInstant());
            int played = existed && EmbeddedSchematic.matches(contentHash, data) ? newest : 0;
            replayVersions.put(schematicId, played);
            return played;
        }

        /**
         * @return the id of the report, null if the reporter already reported this version
         */
        private Integer store(ReportRule rule, String text) {
            SchematicReport.closeOutdated(node, Config.GameModeConfig);

            Integer report = SchematicReport.create(node, version, reporter, rule.key(), text,
                    REPLAY ? SchematicReport.Source.REPLAY : SchematicReport.Source.FIGHT,
                    REPLAY ? Config.ReplayID : null);
            if (report != null && SchematicReport.isThresholdReached(node, version, Config.GameModeConfig)) {
                lockOrigin = locks.origin(SchematicLock.Cause.REPORTS, null, null);
                lock = node.queueSoft(TYPE, lockOrigin);
            }
            return report;
        }
    }
}
