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

package de.steamwar.fightsystem.ai.nav;

/**
 * What a single bot believes the machine looks like. Starts with the undamaged machine and only changes
 * by blocks the bot has seen or touched itself, damage elsewhere stays unknown to it.
 */
public class Knowledge implements BlockView {

    private final MachineMap machine;
    /** Null where nothing is different, looked at far too often for a map */
    private final BlockShape[] changes;

    public Knowledge(MachineMap machine) {
        this.machine = machine;
        this.changes = new BlockShape[machine.volume()];
    }

    @Override
    public BlockShape get(int x, int y, int z) {
        BlockShape change = machine.contains(x, y, z) ? changes[machine.index(x, y, z)] : null;
        return change != null ? change : machine.get(x, y, z);
    }

    public void learn(int x, int y, int z, BlockShape shape) {
        if (!machine.contains(x, y, z)) return;

        changes[machine.index(x, y, z)] = machine.get(x, y, z) == shape ? null : shape;
    }

    /**
     * The block which was placed there is gone. Holes and water stay known.
     */
    public void forgetPlaced(Cell cell) {
        if (!machine.contains(cell.x(), cell.y(), cell.z())) return;

        int index = machine.index(cell.x(), cell.y(), cell.z());
        if (changes[index] != null && changes[index].carries()) changes[index] = null;
    }

    /**
     * Whatever is in the way may be gone by now, like pistons which have moved back. Holes and water stay known.
     */
    public void forgetPlaced() {
        for (int i = 0; i < changes.length; i++) {
            if (changes[i] != null && changes[i].carries()) changes[i] = null;
        }
    }

    /**
     * Looks along a line and learns every block up to the first one blocking the sight. Ends at the border of the own area.
     */
    public void look(BlockView world, double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        Ray.trace(fromX, fromY, fromZ, toX, toY, toZ, (x, y, z) -> {
            if (!machine.contains(x, y, z)) return false;

            BlockShape shape = world.get(x, y, z);
            learn(x, y, z, shape);
            return !shape.blocksSight();
        });
    }
}
