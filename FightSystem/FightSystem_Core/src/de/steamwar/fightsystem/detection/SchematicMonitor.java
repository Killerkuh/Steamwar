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

package de.steamwar.fightsystem.detection;

import de.steamwar.detection.*;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.events.FightSavedEvent;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightSchematic;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.OneShotStateDependent;
import de.steamwar.fightsystem.states.StateDependent;
import de.steamwar.linkage.Linked;
import de.steamwar.sql.CheckedSchematic;
import de.steamwar.sql.NodeData;
import de.steamwar.sql.SchematicLock;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SchematicViolation;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.AnaloguePowerable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Powerable;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.InventoryHolder;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Watches the cannons of approved schematics in real fights. Adds them to the index of the schematic and logs exceeded
 * limits once the fight is saved. Fights that are aborted without a result leave no trace.
 */
@Linked
public class SchematicMonitor implements Listener {

    private static final boolean ENABLED = Config.GameModeConfig.SelfCheck.Enabled && (ArenaMode.Normal.contains(Config.mode) || ArenaMode.Event.contains(Config.mode));
    private static final SchematicType TYPE = Config.GameModeConfig.Schematic.Type;
    private static final Set<SchematicNode.ApprovalState> MONITORED_STATES = Collections.unmodifiableSet(EnumSet.of(
            SchematicNode.ApprovalState.SELF_APPROVED, SchematicNode.ApprovalState.MANUAL_APPROVED, SchematicNode.ApprovalState.QUEUED_SOFT));
    private static final int TNT_FUSE = 80;

    private int recordingStart = 0;
    private List<MonitoredTeam> monitoredTeams = List.of();

    public SchematicMonitor() {
        new OneShotStateDependent(ENABLED, FightState.Recording, () -> recordingStart = Bukkit.getCurrentTick());
        new StateDependent(ENABLED, FightState.TeamFix) {
            @Override
            public void enable() {
                start();
            }

            @Override
            public void disable() {
                stop();
            }
        }.register();
    }

    private void start() {
        List<MonitoredTeam> teams = Fight.teams().stream()
                .filter(team -> team.getFightSchematic().hasSchematic())
                .map(MonitoredTeam::new)
                .toList();
        monitoredTeams = teams;

        Bukkit.getScheduler().runTaskAsynchronously(FightSystem.getPlugin(), () -> {
            List<MonitoredTeam> approved = teams.stream().filter(team -> team.played.isApproved()).toList();
            if (approved.isEmpty()) return;

            Bukkit.getScheduler().runTask(FightSystem.getPlugin(), () -> {
                // The fight can already be over
                if (monitoredTeams != teams) return;
                monitoredTeams = approved;
                Bukkit.getPluginManager().registerEvents(this, FightSystem.getPlugin());
            });
        });
    }

    private void stop() {
        HandlerList.unregisterAll(this);
        monitoredTeams = List.of();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt)) return;

        BlockPosition position = DetectionGeometry.position(event.getLocation());
        boolean ignitedByExplosion = tnt.getFuseTicks() < TNT_FUSE;
        forEachDetector(detector -> detector.tntSpawned(tnt.getEntityId(), position, replayTick(), ignitedByExplosion));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onExplode(EntityExplodeEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt)) return;

        BlockPosition position = DetectionGeometry.position(event.getLocation());
        forEachDetector(detector -> detector.tntExploded(tnt.getEntityId(), position));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        playerInput(event.getPlayer(), event.getBlockPlaced());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        playerInput(event.getPlayer(), event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getClickedBlock() == null || event.useInteractedBlock() == Event.Result.DENY) return;

        playerInput(event.getPlayer(), event.getClickedBlock());
    }

    /**
     * Boarding enemies can fire a cannon too, so the detectors get the inputs of both teams and pick those in their region.
     */
    private void playerInput(Player player, Block block) {
        if (!Fight.fighting(player) || !isCannonInput(block)) return;

        BlockPosition position = DetectionGeometry.position(block.getLocation());
        forEachDetector(detector -> detector.playerInput(position, replayTick()));
    }

    /**
     * Loading TNT, by hand or into a container, and everything that can start a redstone signal.
     */
    private static boolean isCannonInput(Block block) {
        if (block.getType() == Material.TNT || block.getType() == Material.REDSTONE_BLOCK) return true;

        BlockData data = block.getBlockData();
        return data instanceof Powerable || data instanceof AnaloguePowerable || data instanceof Openable || data instanceof Lightable
                || block.getState(false) instanceof InventoryHolder;
    }

    private void forEachDetector(Consumer<CannonDetector> consumer) {
        monitoredTeams.forEach(team -> consumer.accept(team.detector));
    }

    private int replayTick() {
        return Bukkit.getCurrentTick() - recordingStart;
    }

    @EventHandler
    public void onFightSaved(FightSavedEvent event) {
        // Both teams can play the same schematic, the fight counts only once for it
        Map<PlayedSchematic, List<CannonDetector>> detectors = monitoredTeams.stream()
                .collect(Collectors.groupingBy(MonitoredTeam::played, Collectors.mapping(MonitoredTeam::detector, Collectors.toList())));
        stop();

        detectors.forEach((played, detectorsOfSchematic) -> Bukkit.getScheduler().runTaskAsynchronously(FightSystem.getPlugin(), () -> {
            List<CannonSighting> sightings = detectorsOfSchematic.stream().flatMap(detector -> detector.sightings().stream()).toList();
            if (!sightings.isEmpty()) played.record(sightings, event.getFightId());
        }));
    }

    private record MonitoredTeam(PlayedSchematic played, CannonDetector detector) {

        private MonitoredTeam(FightTeam team) {
            this(new PlayedSchematic(team.getFightSchematic()), createDetector(team));
        }

        private static CannonDetector createDetector(FightTeam team) {
            Box ownRegion = DetectionGeometry.box(team.getExtendRegion());
            return new CannonDetector(DetectionGeometry.frame(team), ownRegion, CannonDetector.projectileZone(ownRegion, DetectionGeometry.toEnemy(team)));
        }
    }

    /**
     * Its methods access the database and must not run on the main thread.
     */
    private record PlayedSchematic(int id, int version) {

        private PlayedSchematic(FightSchematic schematic) {
            this(schematic.getId(), schematic.getVersion());
        }

        private boolean isApproved() {
            SchematicNode node = SchematicNode.byId(id);
            // Some modes also allow schematics of other modes, those have their own limits
            return node != null && node.getSchemtype().equals(TYPE) && MONITORED_STATES.contains(node.getApprovalState());
        }

        private void record(List<CannonSighting> sightings, int fightId) {
            SchematicNode node = SchematicNode.byId(id);
            if (node == null) return;

            CannonIndex index = CannonStorage.recordFight(node, version, sightings, fightId);
            List<CannonViolation> violations = index.violations(CannonStorage.limits(Config.GameModeConfig.SelfCheck.Limits), sightings);
            if (violations.isEmpty()) return;

            Set<SchematicViolation.Kind> seenKinds = seenByChecker(node);
            boolean unseen = false;
            for (CannonViolation violation : violations) {
                SchematicViolation.Kind kind = SchematicViolation.Kind.valueOf(violation.getKind().name());
                Integer replayTick = violation.getTick() == null ? null : violation.getTick().intValue();
                Integer cannon = violation.getCannon() == null ? null : CannonStorage.findId(node, version, violation.getCannon());
                SchematicViolation.create(node, version, fightId, replayTick, cannon, kind, violation.getMeasured(), violation.getLimit());
                unseen |= !seenKinds.contains(kind);
            }

            // The owner can have saved a newer version during the fight
            if (Config.GameModeConfig.SelfCheck.AutoLock && unseen && version == NodeData.getRevisions(node)) {
                node.queueSoft(TYPE, new SchematicLock.Origin(SchematicLock.Cause.VIOLATION, fightId, false));
            }
        }

        /**
         * @return the kinds of violations a checker already knew when approving this version. If it is the newest one, all
         * approvals after one of its violations are about it.
         */
        private Set<SchematicViolation.Kind> seenByChecker(SchematicNode node) {
            CheckedSchematic approval = CheckedSchematic.getLastManualApproval(node, TYPE);
            if (approval == null) return Set.of();

            return SchematicViolation.get(node, version).stream()
                    .filter(violation -> violation.getCreatedAt().before(approval.getStartTime()))
                    .map(SchematicViolation::getKind)
                    .collect(Collectors.toSet());
        }
    }
}
