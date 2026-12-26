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

package de.steamwar.bausystem.features.crew;

import de.steamwar.bausystem.features.detonator.Detonator;
import lombok.experimental.UtilityClass;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.Lectern;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.Piston;

/**
 * What a click does to a block.
 */
@UtilityClass
class CrewBlocks {

    static final String PAGE = "page";

    /**
     * @return whether the block only makes sense as trigger, clicking it while recording would start something
     */
    boolean isTrigger(Material type) {
        return type == Material.LEVER || type == Material.NOTE_BLOCK || Tag.BUTTONS.isTagged(type) || isPlate(type);
    }

    /**
     * @return whether changing the block is meant for the mode, unlike doors which are only opened to walk through
     */
    boolean isSetting(Material type) {
        return property(type) != null && !Tag.DOORS.isTagged(type) && type != Material.NOTE_BLOCK;
    }

    boolean isPlate(Material type) {
        return Tag.PRESSURE_PLATES.isTagged(type) || type == Material.TRIPWIRE;
    }

    /**
     * @return whether something like a string is there, which does not move and has to be broken before anything can be placed
     */
    boolean isOccupied(Block block) {
        return block.isPassable() && !block.isReplaceable();
    }

    /**
     * Dispensers and hoppers are part of the machine, taking their TNT would break it.
     *
     * @return whether it is a container with TNT, only one half of large chests
     */
    boolean isTntChest(Block block) {
        if (!(block.getState(false) instanceof Container container)) return false;
        if (block.getBlockData() instanceof Chest chest && chest.getType() == Chest.Type.RIGHT) return false;
        return switch (block.getType()) {
            case DISPENSER, DROPPER, HOPPER, CRAFTER -> false;
            default -> container.getInventory().contains(Material.TNT);
        };
    }

    /**
     * @return whether players need the block to walk around, it can always be used while no mode is recorded
     */
    boolean isPassage(Material type) {
        return Tag.DOORS.isTagged(type) || Tag.FENCE_GATES.isTagged(type);
    }

    /**
     * @return the property changed by a click, null if there is none
     */
    String property(Material type) {
        return switch (type) {
            case REPEATER -> "delay";
            case COMPARATOR -> "mode";
            case LEVER -> "powered";
            case NOTE_BLOCK -> "note";
            case DAYLIGHT_DETECTOR -> "inverted";
            case LECTERN -> PAGE;
            case IRON_DOOR, IRON_TRAPDOOR -> null;
            default -> Tag.TRAPDOORS.isTagged(type) || isPassage(type) ? "open" : null;
        };
    }

    /**
     * @return the current state as {@code property=value}, null if the block has none
     */
    String state(Block block) {
        String property = property(block.getType());
        if (property == null) return null;
        if (block.getState() instanceof Lectern lectern) return PAGE + "=" + lectern.getPage();

        String data = block.getBlockData().getAsString();
        for (String state : data.substring(data.indexOf('[') + 1, data.length() - 1).split(",")) {
            if (state.startsWith(property + "=")) return state;
        }
        throw new IllegalStateException(data + " has no " + property);
    }

    /**
     * Changes the block like a player would, nothing happens if it is another block now.
     */
    void set(Block block, String state) {
        String current = state(block);
        if (current == null || current.equals(state) || !current.split("=")[0].equals(state.split("=")[0])) return;

        if (block.getState() instanceof Lectern lectern) {
            lectern.setPage(Integer.parseInt(state.split("=")[1]));
            lectern.update();
        } else if (block.getType() == Material.LEVER) {
            Detonator.activate(block);
        } else {
            block.setBlockData(block.getBlockData().merge(block.getType().createBlockData("[" + state + "]")));
            // Its output depends on the mode
            if (block.getType() == Material.COMPARATOR) block.tick();
        }
    }

    /**
     * @return what bots have to find there if it should be like now
     */
    String requirement(Block block) {
        if (block.getType().isAir() || block.isLiquid()) return "AIR";

        String state = state(block);
        if (state != null) return state;
        return switch (block.getBlockData()) {
            case Piston piston -> "extended=" + piston.isExtended();
            case Lightable lightable -> "lit=" + lightable.isLit();
            case Openable openable -> "open=" + openable.isOpen();
            default -> "BLOCK";
        };
    }

    /**
     * @return the state after a click
     */
    String next(String state) {
        String[] parts = state.split("=");
        String value = switch (parts[1]) {
            case "true" -> "false";
            case "false" -> "true";
            case "compare" -> "subtract";
            case "subtract" -> "compare";
            default -> {
                int number = Integer.parseInt(parts[1]);
                yield String.valueOf(parts[0].equals("delay") ? number % 4 + 1 : number + 1);
            }
        };
        return parts[0] + "=" + value;
    }
}
