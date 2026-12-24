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

import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.sql.GameModeConfig;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * A rule a schematic can be reported for.
 *
 * @param key   the name of the limit in the config, or the text of the confirmation
 * @param limit the value of the limit as shown to players, null for confirmations
 */
public record ReportRule(String key, Number limit) {

    /**
     * @return the limits and confirmations of the current game mode
     */
    public static List<ReportRule> all() {
        GameModeConfig.SelfCheckConfig selfCheck = Config.GameModeConfig.SelfCheck;
        GameModeConfig.SelfCheckConfig.LimitsConfig limits = selfCheck.Limits;

        List<ReportRule> rules = new ArrayList<>();
        rules.add(new ReportRule("Cannons", limits.Cannons));
        rules.add(new ReportRule("Projectiles", limits.Projectiles));
        rules.add(new ReportRule("MainCannonProjectiles", limits.MainCannonProjectiles));
        rules.add(new ReportRule("AutoCannons", limits.AutoCannons));
        rules.add(new ReportRule("AutoCannonMinShots", limits.AutoCannonMinShots));
        // Players read ticks as redstone ticks, the limit is in game ticks
        rules.add(new ReportRule("AutoCannonMinTicks", limits.AutoCannonMinTicks / 20.0));
        rules.add(new ReportRule("Lights", limits.Lights));
        selfCheck.Confirmations.forEach(confirmation -> rules.add(new ReportRule(confirmation, null)));
        return rules;
    }

    public String displayName(Player player) {
        if (limit == null) return FightSystem.getMessage().parse("REPORT_RULE_CONFIRMATION", player, key);
        return FightSystem.getMessage().parse("REPORT_RULE_" + key, player, limit);
    }
}
