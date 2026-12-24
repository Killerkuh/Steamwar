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

package de.steamwar.fightsystem.highlight;

import de.steamwar.core.SWPlayer;
import de.steamwar.entity.REntityServer;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightPlayer;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.utils.Region;
import lombok.Getter;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Plays the scenes to its audience, one after another. Nothing in the world changes, everything is only sent to the audience.
 */
public class HighlightShow implements Listener {

    static final float VIEW_RANGE = 8;
    private static final int ACTIONBAR_INTERVAL = 10;

    private final HighlightTape tape;
    private final List<HighlightScene> scenes;
    private final Runnable onStop;
    @Getter
    private final REntityServer entityServer = new REntityServer();
    private final HighlightCamera camera = new HighlightCamera(entityServer, Config.SpecSpawn);
    private final BukkitTask task;

    @Getter
    private Vector cameraPosition = Config.SpecSpawn.toVector();
    @Getter
    private Vector cameraTarget;
    private int currentScene = 0;
    private int ticks = 0;
    private boolean stopped = false;

    public HighlightShow(HighlightTape tape, List<HighlightScene> scenes, Runnable onStop) {
        this.tape = tape;
        this.scenes = scenes;
        this.onStop = onStop;
        this.cameraTarget = scenes.getFirst().getCenter();
        Bukkit.getPluginManager().registerEvents(this, FightSystem.getPlugin());
        task = Bukkit.getScheduler().runTaskTimer(FightSystem.getPlugin(), this::tick, 1, 1);
    }

    /**
     * Everybody else could fall or fight while watching.
     */
    public static boolean canWatch(Player player) {
        return player.getGameMode() == GameMode.SPECTATOR && !player.isDead();
    }

    public boolean isWatching(Player player) {
        return SWPlayer.of(player).hasComponent(HighlightSeat.class);
    }

    public List<Player> getAudience() {
        return SWPlayer.allWithSingleComponent(HighlightSeat.class).map(seat -> seat.getSwPlayer().getPlayer()).toList();
    }

    public void join(Player player) {
        if (isWatching(player)) return;

        SWPlayer.of(player).setComponent(new HighlightSeat(player.getLocation()));
        // The clients only know the chunks around the player itself
        player.teleport(Config.SpecSpawn);
        entityServer.addPlayer(player);
        camera.attach(player);
        scenes.get(currentScene).join(player);
    }

    public void leave(Player player) {
        Optional<HighlightSeat> seat = SWPlayer.of(player).getComponent(HighlightSeat.class);
        if (seat.isEmpty()) return;

        release(player);
        player.teleport(seat.get().origin());
    }

    private void release(Player player) {
        SWPlayer.of(player).removeComponent(HighlightSeat.class);
        HighlightCamera.detach(player);
        entityServer.removePlayer(player);
        scenes.get(currentScene).leave(player);
        player.resetTitle();
    }

    /**
     * Stops the show because the arena is reset, so nobody returns to a place that might be forbidden by now.
     */
    public void abort() {
        getAudience().forEach(this::release);
        stop();
    }

    private void stop() {
        if (stopped) return;
        stopped = true;

        task.cancel();
        HandlerList.unregisterAll(this);
        getAudience().forEach(this::leave);
        scenes.get(currentScene).despawn();
        entityServer.close();
        onStop.run();
    }

    void moveCamera(Vector position, Vector target) {
        Region region = Config.PlayerRegion;
        cameraPosition = new Vector(
                Math.clamp(position.getX(), region.getMinX() + 1.0, region.getMaxX() - 1.0),
                Math.clamp(position.getY(), region.getMinY() + 2.0, region.getMaxY() - 1.0),
                Math.clamp(position.getZ(), region.getMinZ() + 1.0, region.getMaxZ() - 1.0)
        );
        cameraTarget = target;
        camera.look(cameraPosition, cameraTarget);
    }

    private void tick() {
        List<Player> audience = getAudience();
        if (audience.isEmpty()) {
            stop();
            return;
        }

        HighlightScene scene = scenes.get(currentScene);
        if (ticks++ % ACTIONBAR_INTERVAL == 0) {
            audience.forEach(player -> FightSystem.getMessage().sendPrefixless("HIGHLIGHT_ACTIONBAR", player, ChatMessageType.ACTION_BAR, currentScene + 1, scenes.size(), scene.getSpeed()));
        }
        if (!scene.tick(this, audience)) return;

        if (currentScene + 1 < scenes.size()) {
            currentScene++;
        } else {
            stop();
            audience.forEach(this::sendSummary);
        }
    }

    private void sendSummary(Player player) {
        FightSystem.getMessage().send("HIGHLIGHT_SUMMARY", player);
        for (Side side : List.of(Side.BLUE, Side.RED)) {
            FightSystem.getMessage().sendPrefixless("HIGHLIGHT_SUMMARY_TEAM", player, team(side).getColoredName(), tape.getLostBlocks(side));
        }
        Stream.concat(Fight.getBlueTeam().getPlayers().stream(), Fight.getRedTeam().getPlayers().stream())
                .filter(fightPlayer -> fightPlayer.getKills() > 0)
                .max(Comparator.comparingInt(FightPlayer::getKills))
                .ifPresent(best -> FightSystem.getMessage().sendPrefixless("HIGHLIGHT_SUMMARY_KILLS", player, best.getTeam().getPrefix() + best.getEntity().getName(), best.getKills()));
        FightSystem.getMessage().sendPrefixless("HIGHLIGHT_AGAIN", player, "/highlights", new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/highlights"));
    }

    static FightTeam team(Side side) {
        return side == Side.BLUE ? Fight.getBlueTeam() : Fight.getRedTeam();
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (e.isSneaking()) leave(e.getPlayer());
    }

    @EventHandler
    public void onGameModeChange(PlayerGameModeChangeEvent e) {
        if (e.getNewGameMode() != GameMode.SPECTATOR) leave(e.getPlayer());
    }
}
