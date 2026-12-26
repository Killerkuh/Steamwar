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

import lombok.AllArgsConstructor;
import org.bukkit.Material;

/**
 * How fast and attentive a bot is. All of them play by the same rules.
 */
@AllArgsConstructor
public enum Difficulty {
    EASY("Easy Bot", Material.WOODEN_SWORD, 40, 10, 6, 12),
    NORMAL("Normal Bot", Material.IRON_SWORD, 15, 5, 5, 24),
    HARD("Hard Bot", Material.DIAMOND_SWORD, 5, 4, 4, 48),
    VERY_HARD("Very Hard Bot", Material.NETHERITE_SWORD, 3, 3, 4, 72),
    INSANE("Insane Bot", Material.TRIDENT, 1, 3, 3, 96),
    /** Faster than any player, places one block every tick */
    PERFECTIONIST("Perfectionist Bot", Material.NETHER_STAR, 0, 0, 3, 128);

    public final String displayName;
    public final Material icon;
    /** Ticks to think before beginning a new task */
    public final int reactionTicks;
    /** Ticks to wait after every placed block or click */
    public final int workTicks;
    /** Ticks per walked block, a sprinting player needs about 4, and 3 while jumping */
    public final int stepTicks;
    /** Amount of directions looked at per glance */
    public final int attention;

    /** While loading a bot walks about this many blocks per TNT */
    private static final double STEPS_PER_BLOCK = 0.2;
    /** Helping has to be worth at least this much time */
    private static final int MIN_HELP_TICKS = 20;

    /**
     * @param work how many blocks each of the others would still have to place without help
     * @param way how many blocks away the helper is
     * @return whether they still have enough to do when the helper arrives
     */
    boolean isWorthTheWay(int work, long way) {
        double needed = work * (Math.max(1, reactionTicks + workTicks) + STEPS_PER_BLOCK * stepTicks);
        return needed >= way * stepTicks + MIN_HELP_TICKS;
    }
}
