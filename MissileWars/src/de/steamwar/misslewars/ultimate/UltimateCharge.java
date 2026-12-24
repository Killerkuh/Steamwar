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

/**
 * Charge of a team ultimate in percent.
 */
public class UltimateCharge {

    public static final double FULL = 100;

    private double percent = 0;

    /**
     * @return true if this call completed the charge
     */
    public boolean add(double amount) {
        if (isReady()) return false;
        percent = Math.min(FULL, percent + amount);
        return isReady();
    }

    public void reset() {
        percent = 0;
    }

    public boolean isReady() {
        return percent >= FULL;
    }

    /**
     * Rounded down, so that 100 is only shown for a complete charge.
     */
    public int getPercent() {
        return (int) percent;
    }
}
