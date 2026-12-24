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
import de.steamwar.message.Message;
import de.steamwar.misslewars.Config;
import de.steamwar.misslewars.MWTeam;
import de.steamwar.misslewars.MissileWars;
import lombok.Getter;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;

/**
 * Charge and rocket of one team.
 */
@Getter
class TeamUltimate {

    private final MWTeam team;
    private final MWTeam enemy;
    private final Material material;
    private final Color glowColor;

    private final UltimateCharge charge = new UltimateCharge();
    private Rocket rocket;

    TeamUltimate(MWTeam team, MWTeam enemy, Material material, Color glowColor) {
        this.team = team;
        this.enemy = enemy;
        this.material = material;
        this.glowColor = glowColor;
    }

    void tick() {
        if (rocket == null) {
            charge(UltimateCharge.FULL / Config.UltimateChargeTime);
            return;
        }
        rocket.tick();
        // Already unset if the impact ended the round
        if (rocket != null && rocket.isFinished()) rocket = null;
    }

    void charge(double amount) {
        if (rocket != null || !charge.add(amount)) return;

        for (Player player : team.getPlayers()) {
            SWPlayer.of(player).using(MissileWars.getMessage()).sendMessage("ROCKET_READY");
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
        }
    }

    void launch(Player pilot) {
        Message message = MissileWars.getMessage();
        if (rocket != null) {
            message.send("ROCKET_ALREADY_FLYING", pilot);
            return;
        }
        if (!charge.isReady()) {
            message.send("ROCKET_NOT_READY", pilot, charge.getPercent());
            return;
        }
        if (pilot.isDead() || pilot.isInsideVehicle()) return;
        if (!FlightMath.isInHalf(pilot.getLocation().getZ(), team.getPortalZ(), enemy.getPortalZ())) {
            message.send("ROCKET_WRONG_HALF", pilot);
            return;
        }

        charge.reset();
        rocket = new Rocket(this, pilot);
        message.broadcast("ROCKET_LAUNCHED", pilot.getDisplayName());
        sendTitle(pilot, "ROCKET_PILOT_TITLE", "ROCKET_PILOT_SUBTITLE");
        for (Player player : enemy.getPlayers()) {
            sendTitle(player, "ROCKET_WARNING_TITLE", "ROCKET_WARNING_SUBTITLE");
            player.playSound(player.getLocation(), Sound.BLOCK_BELL_USE, 1, 0.5f);
        }
    }

    private void sendTitle(Player player, String title, String subtitle) {
        Message message = MissileWars.getMessage();
        player.sendTitle(message.parse(title, player), message.parse(subtitle, player), 5, 50, 10);
    }

    void onRocketShotDown(Player shooter) {
        MissileWars.getMessage().broadcast("ROCKET_SHOT_DOWN", shooter.getDisplayName(), team.getColoredName());
    }

    void onRocketImpact(Player rider) {
        if (rider != null) {
            MissileWars.getMessage().broadcast("ROCKET_IMPACT_RIDDEN", rider.getDisplayName());
        } else {
            MissileWars.getMessage().broadcast("ROCKET_IMPACT", team.getColoredName());
        }
    }

    void reset() {
        if (rocket != null) rocket.remove();
        rocket = null;
        charge.reset();
    }

    void updateBar(BossBar bar, Player viewer) {
        Message message = MissileWars.getMessage();
        String title;
        double progress;
        if (rocket != null) {
            title = message.parse("ROCKET_BAR_FLYING", viewer, team.getColoredName(), rocket.getHealth());
            progress = rocket.getFuel();
        } else if (charge.isReady()) {
            title = message.parse(team.hasPlayer(viewer) ? "ROCKET_BAR_READY_OWN" : "ROCKET_BAR_READY", viewer, team.getColoredName());
            progress = 1;
        } else {
            title = message.parse("ROCKET_BAR_CHARGING", viewer, team.getColoredName(), charge.getPercent());
            progress = charge.getPercent() / UltimateCharge.FULL;
        }
        if (!title.equals(bar.getTitle())) bar.setTitle(title);
        if (progress != bar.getProgress()) bar.setProgress(progress);
    }
}
