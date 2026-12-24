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

package de.steamwar.lobby.tabletop;

import java.util.Random;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Shoots like a human who gets better with every shot.
 */
class BotGunner implements Gunner {

    private static final int AIM_TICKS = 25;
    private static final int MIN_PAUSE = 20;
    private static final int MAX_PAUSE = 60;

    private static final double START_ANGLE_ERROR = Math.toRadians(9);
    private static final double START_POWER_ERROR = 0.15;
    private static final double LEARNING = 0.85;
    private static final double MIN_ERROR = 0.4;

    private final Random random = new Random();
    private final String name;
    private final Vec cannon;
    private final Supplier<Vec> targets;
    private final IntSupplier wind;

    private double error = 1;
    private int pause = MAX_PAUSE;
    private Aim aim = new Aim(0, Math.toRadians(35), 0.5);

    /**
     * @param targets provides points to shoot at
     */
    BotGunner(String name, int side, Supplier<Vec> targets, IntSupplier wind) {
        this.name = name;
        this.cannon = Placement.cannon(side);
        this.targets = targets;
        this.wind = wind;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Aim aim() {
        return aim;
    }

    @Override
    public boolean tick(boolean loaded) {
        if (!loaded) return false;

        pause--;
        if (pause == AIM_TICKS) {
            double elevation = Math.toRadians(random.nextDouble(30, 55));
            aim = Aim.at(cannon, targets.get(), elevation, wind.getAsInt()).withError(random, START_ANGLE_ERROR * error, START_POWER_ERROR * error);
            error = Math.max(MIN_ERROR, error * LEARNING);
        }
        if (pause > 0) return false;

        pause = AIM_TICKS + random.nextInt(MIN_PAUSE, MAX_PAUSE);
        return true;
    }
}
