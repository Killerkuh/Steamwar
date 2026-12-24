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

package de.steamwar.lobby.special.newyear;

import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import de.steamwar.lobby.LobbySystem;
import de.steamwar.lobby.command.PortalCommand;
import net.md_5.bungee.api.chat.ClickEvent;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * "Bleigießen", the German tradition of pouring molten lead into water to read the fortune for the new year.
 */
@Linked
public class NewYearFortune extends SWCommand implements Listener {

    /**
     * Number of NEW_YEAR_FORTUNE_X messages, starting at 0.
     */
    static final int FORTUNES = 12;

    public NewYearFortune() {
        super("bleigiessen", "fortune");
    }

    /**
     * @return {@code true} on New Year's Eve and New Year's Day
     */
    static boolean isAvailable(ZonedDateTime time) {
        ZonedDateTime newYear = NewYearShow.closestNewYear(time);
        return !time.isBefore(newYear.minusDays(1)) && time.isBefore(newYear.plusDays(1));
    }

    /**
     * @return the fortune of a player, which stays the same for the whole year and differs from the one of the year before
     */
    static int fortune(UUID player, int year) {
        return Math.floorMod(Objects.hash(player, year), FORTUNES);
    }

    static void sendHint(Player player) {
        String hover = LobbySystem.getMessage().parse("NEW_YEAR_FORTUNE_HINT_HOVER", player);
        LobbySystem.getMessage().send("NEW_YEAR_FORTUNE_HINT", player, hover, new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/bleigiessen"));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        if (isAvailable(ZonedDateTime.now(NewYearShow.ZONE))) sendHint(event.getPlayer());
    }

    @Register(noTabComplete = true)
    public void genericCommand(Player player) {
        ZonedDateTime now = ZonedDateTime.now(NewYearShow.ZONE);
        // Admins can always use it to try it out
        if (!isAvailable(now) && PortalCommand.noPermissions(player)) {
            LobbySystem.getMessage().send("NEW_YEAR_FORTUNE_UNAVAILABLE", player);
            return;
        }

        int year = NewYearShow.closestNewYear(now).getYear();
        LobbySystem.getMessage().send("NEW_YEAR_FORTUNE_POUR", player, String.valueOf(year));
        LobbySystem.getMessage().sendPrefixless("NEW_YEAR_FORTUNE_" + fortune(player.getUniqueId(), year), player);

        player.playSound(player.getLocation(), Sound.BLOCK_LAVA_EXTINGUISH, 1, 1);
        player.spawnParticle(Particle.CLOUD, player.getLocation().add(player.getLocation().getDirection()).add(0, 1, 0), 20, 0.2, 0.2, 0.2, 0.02);
    }
}
