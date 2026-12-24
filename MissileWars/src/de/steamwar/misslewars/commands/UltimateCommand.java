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


package de.steamwar.misslewars.commands;

import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeValidator;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedInstance;
import de.steamwar.misslewars.Config;
import de.steamwar.misslewars.MissileWars;
import de.steamwar.misslewars.ultimate.RocketUltimate;
import org.bukkit.entity.Player;

@Linked
public class UltimateCommand extends SWCommand {

    @LinkedInstance
    private RocketUltimate rocketUltimate;

    public UltimateCommand() {
        super("ultimate", "ult");
        setMessage(MissileWars.getMessage());
    }

    @Register(description = "ULTIMATE_HELP")
    public void launch(Player player) {
        rocketUltimate.launch(player);
    }

    @Register(value = "charge", noTabComplete = true)
    public void charge(@Validator("testServer") Player player) {
        rocketUltimate.fillCharge(player);
    }

    @Validator(value = "testServer", local = true)
    public TypeValidator<Player> testServerValidator() {
        return (commandSender, player, messageSender) -> {
            if (Config.test()) return true;
            messageSender.send("ULTIMATE_TEST_ONLY");
            return false;
        };
    }
}
