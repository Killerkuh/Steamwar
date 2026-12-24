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

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.block.BlockType;
import de.steamwar.inventory.SWItem;
import de.steamwar.inventory.SWListInv;
import de.steamwar.lobby.LobbySystem;
import de.steamwar.sql.SchematicData;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.UserConfig;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Turns accepted schematics into miniatures. Everything slow happens outside the main thread.
 */
class MiniatureLoader {

    private static final String SCHEMATIC_CONFIG = "lobby-tabletop-schematic";
    private static final int PUBLIC_USER = 0;
    private static final long MAX_VOLUME = 4_000_000;
    private static final int MIN_VOXELS = 30;

    private final Player player;
    private final SteamwarUser user;
    private final int side;
    private final Consumer<VoxelGrid<Material>> callback;
    private boolean loading = false;

    /**
     * @param callback receives loaded miniatures on the main thread
     */
    MiniatureLoader(Player player, int side, Consumer<VoxelGrid<Material>> callback) {
        this.player = player;
        this.user = SteamwarUser.get(player.getUniqueId());
        this.side = side;
        this.callback = callback;
    }

    /**
     * Loads the schematic the player used the last time, if it is still accessible.
     */
    void loadLast() {
        load(() -> {
            String id = UserConfig.getConfig(user.getId(), SCHEMATIC_CONFIG);
            if (id == null) return Optional.empty();

            SchematicNode node = SchematicNode.byId(Integer.parseInt(id));
            if (node == null || !isUsable(node)) return Optional.empty();
            if (node.getOwner() != PUBLIC_USER && !node.accessibleByUser(user)) return Optional.empty();
            return Optional.of(createMiniature(node));
        });
    }

    void openSelection() {
        if (loading) return;

        loading = true;
        Bukkit.getScheduler().runTaskAsynchronously(LobbySystem.getInstance(), () -> {
            List<SchematicNode> nodes = new ArrayList<>();
            try {
                nodes.addAll(SchematicNode.getAll(user));
                nodes.addAll(SchematicNode.getAll(SteamwarUser.byId(PUBLIC_USER)));
                nodes.removeIf(node -> !isUsable(node));
            } finally {
                Bukkit.getScheduler().runTask(LobbySystem.getInstance(), () -> {
                    loading = false;
                    showSelection(nodes);
                });
            }
        });
    }

    private void showSelection(List<SchematicNode> nodes) {
        if (!player.isOnline() || !player.isInsideVehicle()) return;
        if (nodes.isEmpty()) {
            LobbySystem.getMessage().send("TABLETOP_NO_SCHEMATICS", player);
            return;
        }

        List<SWListInv.SWListEntry<SchematicNode>> entries = new ArrayList<>();
        for (SchematicNode node : nodes) {
            String owner = LobbySystem.getMessage().parse(node.getOwner() == PUBLIC_USER ? "TABLETOP_SELECT_PUBLIC" : "TABLETOP_SELECT_OWN", player);
            List<String> lore = List.of("§7" + node.getSchemtype().name(), owner);
            entries.add(new SWListInv.SWListEntry<>(new SWItem(SWItem.getMaterial(node.getItem()), "§e" + node.getName(), lore, false, click -> {
            }), node));
        }
        new SWListInv<>(player, LobbySystem.getMessage().parse("TABLETOP_SELECT_TITLE", player), false, entries, (click, node) -> {
            player.closeInventory();
            load(() -> {
                VoxelGrid<Material> miniature = createMiniature(node);
                UserConfig.updatePlayerConfig(user.getId(), SCHEMATIC_CONFIG, String.valueOf(node.getId()));
                return Optional.of(miniature);
            });
        }).open();
    }

    private static boolean isUsable(SchematicNode node) {
        return !node.isDir() && node.getSchemtype().fightType();
    }

    private interface Source {
        Optional<VoxelGrid<Material>> load() throws IOException;
    }

    private void load(Source source) {
        if (loading) return;

        loading = true;
        Bukkit.getScheduler().runTaskAsynchronously(LobbySystem.getInstance(), () -> {
            Optional<VoxelGrid<Material>> miniature = Optional.empty();
            boolean failed = false;
            try {
                miniature = source.load();
            } catch (IOException | RuntimeException e) {
                failed = true;
                LobbySystem.getInstance().getLogger().log(Level.WARNING, "Could not create a miniature for " + user.getUserName(), e);
            }
            finishLoading(miniature, failed);
        });
    }

    private void finishLoading(Optional<VoxelGrid<Material>> miniature, boolean failed) {
        Bukkit.getScheduler().runTask(LobbySystem.getInstance(), () -> {
            loading = false;
            miniature.ifPresent(callback);
            if (failed && player.isOnline()) LobbySystem.getMessage().send("TABLETOP_LOAD_FAILED", player);
        });
    }

    private VoxelGrid<Material> createMiniature(SchematicNode node) throws IOException {
        try (Clipboard clipboard = new SchematicData(node).load()) {
            BlockVector3 size = clipboard.getDimensions();
            long volume = (long) size.x() * size.y() * size.z();
            if (volume > MAX_VOLUME) throw new IOException("Schematic " + node.getId() + " is too large: " + size);

            BlockVector3 min = clipboard.getMinimumPoint();
            Map<BlockType, Optional<Material>> materials = new HashMap<>();
            VoxelGrid<Material> grid = new HullSampler<>(size.x(), size.y(), size.z(), (x, y, z) -> {
                BlockType type = clipboard.getBlock(min.add(x, y, z)).getBlockType();
                return materials.computeIfAbsent(type, this::toMaterial).orElse(null);
            }).sample(Placement.MAX_SIZE_X, Placement.MAX_SIZE_Y, Placement.MAX_SIZE_Z, Material.GRAY_CONCRETE);

            if (grid.count() < MIN_VOXELS) throw new IOException("Schematic " + node.getId() + " has too few blocks");
            return grid;
        }
    }

    /**
     * @return a full block that looks like the given one or empty for blocks that are not part of the hull
     */
    private Optional<Material> toMaterial(BlockType type) {
        Material material = BukkitAdapter.adapt(type);
        if (material == null || !material.isSolid()) return Optional.empty();

        // Pink is replaced by the team color in fights
        String name = material.name().replace("PINK_", side == 0 ? "BLUE_" : "RED_");
        for (String shape : List.of("_STAIRS", "_SLAB", "_WALL")) {
            if (!name.endsWith(shape)) continue;

            String base = name.substring(0, name.length() - shape.length());
            return List.of(base, base + "S", base + "_PLANKS", base + "_BLOCK").stream()
                    .map(Material::getMaterial)
                    .filter(candidate -> candidate != null && candidate.isOccluding())
                    .findFirst();
        }

        Material block = Material.getMaterial(name.replace("GLASS_PANE", "GLASS"));
        if (block == null) block = material;
        boolean isHull = block.isOccluding() || block.name().endsWith("GLASS") || block.name().endsWith("_LEAVES");
        return isHull ? Optional.of(block) : Optional.empty();
    }
}
