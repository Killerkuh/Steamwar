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


package de.steamwar.misslewars.ultimate;

import de.steamwar.core.SWPlayer;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;

/**
 * Boss bars of one player, as the titles are translated per player.
 */
@Getter
class UltimateBars implements SWPlayer.Component {

    private final BossBar red = Bukkit.createBossBar("", BarColor.RED, BarStyle.SEGMENTED_10);
    private final BossBar blue = Bukkit.createBossBar("", BarColor.BLUE, BarStyle.SEGMENTED_10);

    @Override
    public void onMount(SWPlayer player) {
        blue.addPlayer(player.getPlayer());
        red.addPlayer(player.getPlayer());
    }

    @Override
    public void onUnmount(SWPlayer player) {
        blue.removeAll();
        red.removeAll();
    }
}
