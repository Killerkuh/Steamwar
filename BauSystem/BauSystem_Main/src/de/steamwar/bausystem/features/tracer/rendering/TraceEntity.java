/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

package de.steamwar.bausystem.features.tracer.rendering;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.configplayer.Config;
import de.steamwar.bausystem.features.tracer.TNTPoint;
import de.steamwar.bausystem.features.tracer.Trace;
import de.steamwar.bausystem.features.tracer.TraceManager;
import de.steamwar.entity.RBlockDisplay;
import de.steamwar.entity.REntityAction;
import de.steamwar.entity.REntityServer;
import de.steamwar.entity.RInteraction;
import lombok.Getter;
import net.md_5.bungee.api.chat.ClickEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Wrapper for the rendering of a record bundle
 */
public class TraceEntity extends RBlockDisplay {

    public static final float TNT_VISUAL_SCALE = 0.98F;
    public static final float TNT_VISUAL_OFFSET = -TNT_VISUAL_SCALE / 2.0F;
    public static final Transformation TNT_VISUAL_TRANSFORM = new Transformation(
            new Vector3f(TNT_VISUAL_OFFSET, 0.0F, TNT_VISUAL_OFFSET),
            new Quaternionf(0, 0, 0, 1),
            new Vector3f(TNT_VISUAL_SCALE, TNT_VISUAL_SCALE, TNT_VISUAL_SCALE),
            new Quaternionf(0, 0, 0, 1)
    );

    /**
     * Size of the marker showing where a tnt was at a tick
     */
    private static final float TICK_MARKER_SCALE = 0.2F;

    /**
     * Size of the marker showing an explosion. Bigger than the tick marker, as tnt often explodes where it was the tick before
     */
    private static final float EXPLOSION_MARKER_SCALE = 0.3F;

    /**
     * Paths of bundled tnts starting and ending closer together than this are only rendered once
     */
    private static final double SAME_PATH_DISTANCE_SQUARED = 0.0625 * 0.0625;

    /**
     * The records represented by this REntity
     */
    @Getter
    private final List<TNTPoint> records;

    /**
     * A string of all unique tnt records
     */
    private final String uniqueTntIdsString;

    private final Trace trace;
    private final RInteraction hitbox;

    /**
     * The glass showing the way the tnts took to get here
     */
    private final List<RBlockDisplay> path = new ArrayList<>();

    private final Location location;
    private final boolean isExplosion;

    /**
     * Whether the path between the given record and its predecessor should be rendered by {@link #showPath()}
     */
    private final Predicate<TNTPoint> isConnected;

    public TraceEntity(REntityServer server, Location location, boolean isExplosion, List<TNTPoint> records, Trace trace, Predicate<TNTPoint> isConnected) {
        super(server, location);
        Material material = isExplosion ? Material.RED_STAINED_GLASS : Material.TNT;
        this.records = records;
        this.trace = trace;
        this.location = location;
        this.isExplosion = isExplosion;
        this.isConnected = isConnected;
        uniqueTntIdsString = records.stream().map(TNTPoint::getTntId).distinct().map(Object::toString).collect(Collectors.joining(" "));
        hitbox = new RInteraction(server, location);
        hitbox.setInteractionHeight(TNT_VISUAL_SCALE);
        hitbox.setInteractionWidth(TNT_VISUAL_SCALE);
        hitbox.setCallback((player, action) -> {
            if (action == REntityAction.INTERACT) {
                printIntoChat(player);
            }
        });
        setTransform(TNT_VISUAL_TRANSFORM);
        setBlock(material.createBlockData());
    }

    /**
     * Transformation for a small cube in the center of a tnt
     */
    private static Transformation getMarkerTransform(float scale) {
        return new Transformation(
                new Vector3f(-scale / 2.0F, (TNT_VISUAL_SCALE - scale) / 2.0F, -scale / 2.0F),
                new Quaternionf(0, 0, 0, 1),
                new Vector3f(scale, scale, scale),
                new Quaternionf(0, 0, 0, 1)
        );
    }

    /**
     * Renders the way the tnts took to get here as glass and shrinks this entity to a marker inside of it
     */
    public void showPath() {
        setTransform(getMarkerTransform(isExplosion ? EXPLOSION_MARKER_SCALE : TICK_MARKER_SCALE));
        if (isExplosion) {
            setBlock(Material.RED_CONCRETE.createBlockData());
        }

        boolean isPathStart = false;
        List<List<Location>> renderedPaths = new ArrayList<>();

        for (TNTPoint record : records) {
            TNTPoint previous = isConnected.test(record) ? record.getPrevious().orElse(null) : null;
            if (previous == null) {
                isPathStart = true;
                continue;
            }

            List<Location> corners = TracePath.getCorners(previous, record);
            if (renderedPaths.stream().anyMatch(rendered -> isSamePath(rendered, corners))) continue;
            renderedPaths.add(corners);

            for (int i = 1; i < corners.size(); i++) {
                Location from = corners.get(i - 1);
                Location to = corners.get(i);
                if (TracePath.isVisible(from, to)) {
                    addGlass(from, TracePath.getSegmentTransform(from, to));
                }
            }
        }

        if (isPathStart) {
            addGlass(location, TNT_VISUAL_TRANSFORM);
        }
    }

    private static boolean isSamePath(List<Location> a, List<Location> b) {
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).distanceSquared(b.get(i)) > SAME_PATH_DISTANCE_SQUARED) return false;
        }
        return true;
    }

    private void addGlass(Location location, Transformation transformation) {
        RBlockDisplay glass = new RBlockDisplay(server, location);
        glass.setTransform(transformation);
        glass.setBlock(Material.WHITE_STAINED_GLASS.createBlockData());
        if (isGlowing()) {
            glass.setGlowing(true);
        }
        path.add(glass);
    }

    @Override
    public void setGlowing(boolean glowing) {
        super.setGlowing(glowing);
        path.forEach(glass -> glass.setGlowing(glowing));
    }

    @Override
    public void die() {
        hitbox.die();
        path.forEach(RBlockDisplay::die);
        super.die();
    }

    /**
     * Message for printing the data contained in this wrapper into player chat
     *
     * @param player the player the message should be printed for
     */
    public void printIntoChat(Player player) {
        if (!Config.STORE.get(player).isTntClickDetails()) {
            return;
        }
        TNTPoint representative = records.get(0);

        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_HEADER", player);
        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_FUSE_TIME", player, representative.getFuse());
        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_POSITION_X", player, representative.getLocation().getX() + "");
        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_POSITION_Y", player, representative.getLocation().getY() + "");
        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_POSITION_Z", player, representative.getLocation().getZ() + "");
        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_VELOCITY_X", player, representative.getVelocity().getX() + "");
        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_VELOCITY_Y", player, representative.getVelocity().getY() + "");
        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_VELOCITY_Z", player, representative.getVelocity().getZ() + "");
        BauSystem.MESSAGE.sendPrefixless("TNT_CLICK_ISOLATE", player, BauSystem.MESSAGE.parse("TRACE_MESSAGE_CLICK_ISOLATE", player), new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/trace isolate " + TraceManager.instance.getId(trace) + " " + uniqueTntIdsString));
    }
}
